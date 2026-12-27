package com.chakchak.controller;

import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.dto.ScreenshotDetail;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.CategoryService;
import com.chakchak.service.LibraryService;
import com.chakchak.service.DeleteService;
import com.chakchak.service.ExpiryNotAvailableException;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.ExpiryWarningRequiredException;
import com.chakchak.service.FolderSelectionService;
import com.chakchak.service.ScreenshotEditService;
import com.chakchak.service.ScreenshotNotSortableException;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.service.ScreenshotService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/archive")
@RequiredArgsConstructor
public class ArchiveController {

    /** 상세나 삭제 확인을 알림 탭에서 열었다는 표시 */
    private static final String FROM_INBOX = "notifications";
    /** 상세를 검색 결과에서 열었다는 표시 */
    private static final String FROM_SEARCH = "search";
    /** 상세를 직접 정리의 결과에서 열었다는 표시 */
    private static final String FROM_DONE = "done";
    private static final String FROM_HOME = "home";
    /** 삭제 확인을 상세에서 열었다는 표시. 취소하면 상세로 돌아간다. */
    private static final String BACK_DETAIL = "detail";

    private final TabGuide tabGuide;
    private final ArchiveService archiveService;
    private final LibraryService libraryService;
    private final CategoryService categoryService;
    private final ScreenshotService screenshotService;
    private final DeleteService deleteService;
    private final ExpiryService expiryService;
    private final FolderSelectionService folderSelectionService;
    private final ScreenshotEditService screenshotEditService;

    @GetMapping
    public String folders(@AuthenticationPrincipal LoginUser loginUser,
                          HttpServletRequest request, HttpServletResponse response, Model model) {
        model.addAttribute("archive", archiveService.folders(loginUser.getId()));
        model.addAttribute("summary", screenshotService.summarize(loginUser.getId()));
        tabGuide.show(GuideTab.ARCHIVE, loginUser.getId(), request, model);
        return "archive";
    }

    @GetMapping("/categories/{id}")
    public String category(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model) {
        model.addAttribute("folder", archiveService.category(loginUser.getId(), id));
        model.addAttribute("folderUrl", "/archive/categories/" + id);
        model.addAttribute("moveTargets", categoryService.findMine(loginUser.getId()).stream()
                .filter(category -> !category.id().equals(id))
                .toList());
        return "archive-folder";
    }

    @GetMapping("/unsorted")
    public String unsorted(@AuthenticationPrincipal LoginUser loginUser,
                           @RequestParam(defaultValue = "false") boolean organized, Model model) {
        model.addAttribute("photos", libraryService.unsorted(loginUser.getId()));
        // 한 장을 정리하고 돌아온 경우
        if (organized) {
            model.addAttribute("message", "정리했어요.");
        }
        return "unsorted";
    }

    /** @param back 'pick'이면 사진 고르기 화면에서 지운 것이다. */
    @PostMapping("/unsorted/delete-selected")
    public String deleteSelectedUnsorted(@AuthenticationPrincipal LoginUser loginUser,
                                         @RequestParam(name = "item", defaultValue = "") List<Long> items,
                                         @RequestParam(name = "deleteAck", defaultValue = "0") int seen,
                                         @RequestParam(required = false) String back,
                                         RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("message",
                    deletedMessage(folderSelectionService.deleteUnsorted(loginUser.getId(), items, seen)));
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
        }
        return "pick".equals(back) ? "redirect:/pick" : "redirect:/archive/unsorted";
    }

    @PostMapping("/categories/{id}/move")
    public String moveSelected(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                               @RequestParam(name = "item", defaultValue = "") List<Long> items,
                               @RequestParam Long target,
                               @RequestParam(name = "moveAck", defaultValue = "0") int seen,
                               RedirectAttributes redirectAttributes) {
        try {
            int moved = folderSelectionService.move(loginUser.getId(), id, target, items, seen);
            redirectAttributes.addFlashAttribute("message", moved + "장을 옮겼어요.");
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
        }
        return "redirect:/archive/categories/" + id;
    }

    /** '나중에'는 '미정리'에 합쳤다. 예전 주소는 미정리 화면으로 보낸다. */
    @GetMapping("/later")
    public String later() {
        return "redirect:/archive/unsorted";
    }

    @PostMapping("/categories/{id}/remove")
    public String removeSelected(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                 @RequestParam(name = "item", defaultValue = "") List<Long> items,
                                 @RequestParam(name = "removeAck", defaultValue = "0") int seen,
                                 RedirectAttributes redirectAttributes) {
        try {
            int moved = folderSelectionService.removeFromFolder(loginUser.getId(), id, items, seen);
            redirectAttributes.addFlashAttribute("message", moved + "장을 '미정리'로 옮겼어요.");
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
        }
        return "redirect:/archive/categories/" + id;
    }

    @PostMapping("/categories/{id}/delete-selected")
    public String deleteSelected(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                 @RequestParam(name = "item", defaultValue = "") List<Long> items,
                                 @RequestParam(name = "deleteAck", defaultValue = "0") int seen,
                                 RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("message",
                    deletedMessage(folderSelectionService.delete(loginUser.getId(), id, items, seen)));
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
        }
        return "redirect:/archive/categories/" + id;
    }

    @PostMapping("/later/delete-selected")
    public String deleteSelectedLater(@AuthenticationPrincipal LoginUser loginUser,
                                      @RequestParam(name = "item", defaultValue = "") List<Long> items,
                                      @RequestParam(name = "deleteAck", defaultValue = "0") int seen,
                                      RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("message",
                    deletedMessage(folderSelectionService.delete(loginUser.getId(), null, items, seen)));
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
        }
        return "redirect:/archive/later";
    }

    @PostMapping("/screenshots/{id}/remove")
    public String remove(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @RequestParam(required = false) String from,
                         @RequestParam(name = "removeAck", defaultValue = "0") int seen, HttpSession session,
                         RedirectAttributes redirectAttributes) {
        // 옮긴 뒤에 돌아갈 폴더를 먼저 확인한다.
        ScreenshotDetail screenshot = archiveService.detail(loginUser.getId(), id);
        try {
            if (folderSelectionService.removeFromFolder(loginUser.getId(), id, seen)) {
                redirectAttributes.addFlashAttribute("message", "'미정리'로 옮겼어요.");
            }
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
            return "redirect:" + detailUrl(id, origin(from));
        }
        return "redirect:" + returnUrl(from, screenshot, session);
    }

    @GetMapping("/screenshots/{id}")
    public String detail(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @RequestParam(required = false) String from, HttpSession session, Model model) {
        model.addAttribute("screenshot", archiveService.detail(loginUser.getId(), id));
        model.addAttribute("from", origin(from));
        model.addAttribute("inboxUrl", InboxReturn.url(session));
        model.addAttribute("doneUrl", DoneReturn.url(session));
        model.addAttribute("categories", categoryService.findMine(loginUser.getId()));
        return "screenshot-detail";
    }

    @PostMapping("/screenshots/{id}/title")
    public String title(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                        @RequestParam(defaultValue = "") String title, @RequestParam(required = false) String from,
                        RedirectAttributes redirectAttributes) {
        edit(redirectAttributes, () -> screenshotEditService.rename(loginUser.getId(), id, title), "저장했어요.");
        return "redirect:" + detailUrl(id, origin(from));
    }

    @PostMapping("/screenshots/{id}/memo")
    public String memo(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                       @RequestParam(defaultValue = "") String memo, @RequestParam(required = false) String from,
                       RedirectAttributes redirectAttributes) {
        edit(redirectAttributes, () -> screenshotEditService.note(loginUser.getId(), id, memo), "저장했어요.");
        return "redirect:" + detailUrl(id, origin(from));
    }

    @PostMapping("/screenshots/{id}/move")
    public String move(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, @RequestParam Long target,
                       @RequestParam(required = false) String title, @RequestParam(required = false) String from,
                       @RequestParam(name = "moveAck", defaultValue = "0") int seen,
                       RedirectAttributes redirectAttributes) {
        edit(redirectAttributes, () -> screenshotEditService.move(loginUser.getId(), id, target, title, seen),
                "옮겼어요.");
        return "redirect:" + detailUrl(id, origin(from));
    }

    /** 입력이 잘못됐거나 바꿀 수 없는 상태면 상세에서 알린다. */
    private static void edit(RedirectAttributes redirectAttributes, Runnable change, String done) {
        try {
            change.run();
            redirectAttributes.addFlashAttribute("message", done);
        } catch (InvalidDraftException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        } catch (ExpiryWarningRequiredException e) {
            askAgain(redirectAttributes, e);
        } catch (ScreenshotNotSortableException e) {
            redirectAttributes.addFlashAttribute("error", "분석 중인 사진이에요. 분석이 끝난 뒤에 바꿔 주세요.");
        }
    }

    @PostMapping("/screenshots/{id}/expiry")
    public String expiry(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @RequestParam ExpiryChoice choice,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         @RequestParam(required = false) String from, RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("message",
                    expiryService.choose(loginUser.getId(), id, new ExpirySelection(choice, date)));
        } catch (InvalidDraftException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        } catch (ExpiryNotAvailableException e) {
            redirectAttributes.addFlashAttribute("error", "알림이 켜진 폴더의 스크린샷만 만료일을 지정할 수 있어요.");
        }
        return "redirect:" + detailUrl(id, origin(from));
    }

    @GetMapping("/screenshots/{id}/delete")
    public String confirmDelete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                                @RequestParam(required = false) String from,
                                @RequestParam(required = false) String back, HttpSession session, Model model) {
        model.addAttribute("screenshot", archiveService.detail(loginUser.getId(), id));
        String origin = origin(from);
        model.addAttribute("from", origin);
        // 알림 탭의 줄이나 만료일 화면에서 열었으면 알림 탭으로, 상세에서 열었으면 상세로 돌아간다.
        model.addAttribute("cancelUrl", FROM_INBOX.equals(origin) && !BACK_DETAIL.equals(back)
                ? InboxReturn.url(session) : detailUrl(id, origin));
        return "screenshot-delete";
    }

    @PostMapping("/screenshots/{id}/delete")
    public String delete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @RequestParam(required = false) String from,
                         @RequestParam(name = "deleteAck", defaultValue = "0") int seen, HttpSession session,
                         RedirectAttributes redirectAttributes) {
        // 지운 뒤에 돌아갈 폴더를 먼저 확인한다.
        ScreenshotDetail screenshot = archiveService.detail(loginUser.getId(), id);
        try {
            deleteService.delete(loginUser.getId(), id, seen);
        } catch (ExpiryWarningRequiredException e) {
            // 확인 화면이 지금의 경고를 보여준다.
            return "redirect:/archive/screenshots/" + id + "/delete"
                    + (origin(from) == null ? "" : "?from=" + origin(from));
        }
        redirectAttributes.addFlashAttribute("message", "삭제했습니다. 사진의 원본은 남아 있어요.");
        return "redirect:" + returnUrl(from, screenshot, session);
    }

    /** 상세를 열어 온 곳. 보관함에서 열었으면 바꾸기 전에 있던 폴더다. */
    private static String returnUrl(String from, ScreenshotDetail before, HttpSession session) {
        if (FROM_INBOX.equals(from)) {
            return InboxReturn.url(session);
        }
        if (FROM_SEARCH.equals(from)) {
            return "/search#return";
        }
        if (FROM_DONE.equals(from)) {
            return DoneReturn.url(session);
        }
        if (FROM_HOME.equals(from)) {
            return "/";
        }
        if (before.categoryId() != null) {
            return "/archive/categories/" + before.categoryId();
        }
        return "/archive/unsorted";
    }

    private static void askAgain(RedirectAttributes redirectAttributes, ExpiryWarningRequiredException e) {
        redirectAttributes.addFlashAttribute("error", e.getMessage() + " 다시 확인해 주세요.");
    }

    private static String deletedMessage(int count) {
        return count + "장을 삭제했습니다. 사진의 원본은 남아 있어요.";
    }

    /** 알려진 값만 받는다. 그 외에는 보관함에서 연 것으로 본다. */
    private static String origin(String from) {
        return FROM_SEARCH.equals(from) || FROM_INBOX.equals(from) || FROM_DONE.equals(from)
                || FROM_HOME.equals(from) ? from : null;
    }

    private static String detailUrl(Long id, String origin) {
        return "/archive/screenshots/" + id + (origin == null ? "" : "?from=" + origin);
    }
}
