package com.chakchak.controller;

import com.chakchak.domain.InvalidDraftException;
import com.chakchak.dto.DoneResult;
import com.chakchak.dto.ErrorResponse;
import com.chakchak.dto.OrganizeRequest;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.DeleteService;
import com.chakchak.service.ExpiryWarningRequiredException;
import com.chakchak.service.LibraryService;
import com.chakchak.service.OrganizeService;
import com.chakchak.service.ScreenshotNotSortableException;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.List;

/** 직접 정리: 사진 고르기, 한 장씩 정리, 결과 */
@Controller
@RequiredArgsConstructor
public class OrganizeController {

    /** 미정리 목록에서 한 장을 열었다는 표시. 끝나면 목록으로 돌아간다. */
    private static final String FROM_UNSORTED = "unsorted";

    private final LibraryService libraryService;
    private final OrganizeService organizeService;
    private final DeleteService deleteService;
    private final CategoryService categoryService;

    @GetMapping("/pick")
    public String pick(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("photos", libraryService.unsorted(loginUser.getId()));
        return "pick";
    }

    @GetMapping("/organize")
    public String organize(@AuthenticationPrincipal LoginUser loginUser,
                           @RequestParam(value = "pick", defaultValue = "") List<Long> picked,
                           @RequestParam(required = false) String from, Model model) {
        model.addAttribute("items", libraryService.toOrganize(loginUser.getId(), picked));
        model.addAttribute("categories", categoryService.findMine(loginUser.getId()));
        model.addAttribute("fromUnsorted", FROM_UNSORTED.equals(from));
        return "organize";
    }

    @PostMapping("/organize/{id}")
    public ResponseEntity<Void> complete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                         OrganizeRequest request) {
        organizeService.complete(loginUser.getId(), id, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/organize/{id}/later")
    public ResponseEntity<Void> later(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                      OrganizeRequest request) {
        organizeService.later(loginUser.getId(), id, request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/organize/{id}/delete")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                       @RequestParam(name = "deleteAck", defaultValue = "0") int seen) {
        deleteService.delete(loginUser.getId(), id, seen);
        return ResponseEntity.noContent().build();
    }

    /** @param items 이번에 넘겨 본 사진 */
    @GetMapping("/organize/done")
    public String done(@AuthenticationPrincipal LoginUser loginUser,
                       @RequestParam(value = "item", defaultValue = "") List<Long> items, HttpSession session,
                       Model model) {
        DoneResult result = libraryService.done(loginUser.getId(), items);
        if (result.items().isEmpty()) {
            return "redirect:/";
        }
        DoneReturn.remember(session, items);
        model.addAttribute("result", result);
        return "organize-done";
    }

    @ExceptionHandler(InvalidDraftException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ResponseBody
    public ErrorResponse invalid(InvalidDraftException e) {
        return new ErrorResponse(e.getMessage());
    }

    @ExceptionHandler(ScreenshotNotSortableException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    @ResponseBody
    public ErrorResponse analyzing() {
        return new ErrorResponse("분석 중인 사진이에요. 분석이 끝난 뒤에 정리해 주세요.");
    }

    @ExceptionHandler(ExpiryWarningRequiredException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    @ResponseBody
    public ErrorResponse expiryWarning(ExpiryWarningRequiredException e) {
        return new ErrorResponse(e.getMessage());
    }
}
