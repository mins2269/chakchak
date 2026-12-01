package com.chakchak.controller;

import com.chakchak.domain.InvalidDraftException;
import com.chakchak.dto.ApplyItem;
import com.chakchak.dto.ApplySummary;
import com.chakchak.dto.DraftRequest;
import com.chakchak.dto.ErrorResponse;
import com.chakchak.dto.SortSession;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ApplyService;
import com.chakchak.service.CategoryRequiredException;
import com.chakchak.service.CategoryService;
import com.chakchak.service.ResultChangedException;
import com.chakchak.service.ScreenshotNotSortableException;
import com.chakchak.service.SortService;
import jakarta.validation.Valid;
import java.util.List;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class SortController {

    private final SortService sortService;
    private final CategoryService categoryService;
    private final ApplyService applyService;

    @GetMapping("/sort")
    public String sort(@AuthenticationPrincipal LoginUser loginUser,
                       @RequestParam(defaultValue = "false") boolean later,
                       @RequestParam(required = false) Long item, Model model) {
        SortSession session = sortService.open(loginUser.getId(), later);
        model.addAttribute("later", later);
        model.addAttribute("sortSession", session);
        // 결과에서 '수정'을 누르면 그 항목부터 보여준다.
        model.addAttribute("startIndex", session.indexOf(item));
        model.addAttribute("categories", categoryService.findMine(loginUser.getId()));
        return "sort";
    }

    @GetMapping("/sort/result")
    public String result(@AuthenticationPrincipal LoginUser loginUser,
                         @RequestParam(defaultValue = "false") boolean later, Model model) {
        model.addAttribute("later", later);
        model.addAttribute("result", sortService.result(loginUser.getId(), later));
        return "sort-result";
    }

    /** @param items 결과 화면에 보여준 항목. "스크린샷id_임시저장버전" 형식 */
    @PostMapping("/sort/apply")
    public String apply(@AuthenticationPrincipal LoginUser loginUser,
                        @RequestParam(defaultValue = "false") boolean later,
                        @RequestParam(value = "item", defaultValue = "") List<String> items,
                        RedirectAttributes redirectAttributes) {
        try {
            ApplySummary summary = applyService.apply(loginUser.getId(), items.stream().map(this::parse).toList());
            redirectAttributes.addFlashAttribute("message", "정리 %d장, 나중에 %d장, 삭제 %d장을 적용했습니다."
                    .formatted(summary.organized(), summary.later(), summary.deleted())
                    + (summary.deleted() > 0 ? " 사진의 원본은 남아 있어요." : ""));
            return "redirect:/";
        } catch (ResultChangedException e) {
            redirectAttributes.addFlashAttribute("error", "이미 적용했거나 내용이 바뀌었습니다. 다시 확인해 주세요.");
        } catch (CategoryRequiredException e) {
            redirectAttributes.addFlashAttribute("error", "카테고리를 골라 주세요.");
        }
        redirectAttributes.addAttribute("later", later);
        return "redirect:/sort/result";
    }

    private ApplyItem parse(String value) {
        String[] parts = value.split("_", -1);
        try {
            if (parts.length == 2) {
                return new ApplyItem(Long.parseLong(parts[0]), Long.parseLong(parts[1]));
            }
        } catch (NumberFormatException e) {
            // 아래에서 잘못된 요청으로 처리한다.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    @PutMapping("/screenshots/{id}/draft")
    @ResponseBody
    public ResponseEntity<Void> saveDraft(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                          @Valid @RequestBody DraftRequest request) {
        sortService.saveDraft(loginUser.getId(), id, request);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(InvalidDraftException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ResponseBody
    public ErrorResponse invalidDraft(InvalidDraftException e) {
        return new ErrorResponse(e.getMessage());
    }

    @ExceptionHandler(ScreenshotNotSortableException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    @ResponseBody
    public ErrorResponse notSortable() {
        return new ErrorResponse("이미 정리했거나 분석 중인 스크린샷입니다. 새로고침해 주세요.");
    }
}
