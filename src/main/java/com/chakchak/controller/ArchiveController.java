package com.chakchak.controller;

import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.dto.ScreenshotDetail;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.DeleteService;
import com.chakchak.service.ExpiryNotAvailableException;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.ScreenshotService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.LocalDate;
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
    /** 삭제 확인을 상세에서 열었다는 표시. 취소하면 상세로 돌아간다. */
    private static final String BACK_DETAIL = "detail";

    private final TabGuide tabGuide;
    private final ArchiveService archiveService;
    private final ScreenshotService screenshotService;
    private final DeleteService deleteService;
    private final ExpiryService expiryService;

    @GetMapping
    public String folders(@AuthenticationPrincipal LoginUser loginUser,
                          HttpServletRequest request, HttpServletResponse response, Model model) {
        model.addAttribute("archive", archiveService.folders(loginUser.getId()));
        model.addAttribute("summary", screenshotService.summarize(loginUser.getId()));
        tabGuide.show(GuideTab.ARCHIVE, loginUser.getId(), request, response, model);
        return "archive";
    }

    @GetMapping("/categories/{id}")
    public String category(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model) {
        model.addAttribute("folder", archiveService.category(loginUser.getId(), id));
        model.addAttribute("later", false);
        return "archive-folder";
    }

    @GetMapping("/later")
    public String later(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("folder", archiveService.later(loginUser.getId()));
        model.addAttribute("later", true);
        return "archive-folder";
    }

    @GetMapping("/screenshots/{id}")
    public String detail(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @RequestParam(required = false) String from, HttpSession session, Model model) {
        model.addAttribute("screenshot", archiveService.detail(loginUser.getId(), id));
        model.addAttribute("from", origin(from));
        model.addAttribute("inboxUrl", InboxReturn.url(session));
        return "screenshot-detail";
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
                         @RequestParam(required = false) String from, HttpSession session,
                         RedirectAttributes redirectAttributes) {
        // 지운 뒤에 돌아갈 폴더를 먼저 확인한다.
        ScreenshotDetail screenshot = archiveService.detail(loginUser.getId(), id);
        deleteService.delete(loginUser.getId(), id);
        redirectAttributes.addFlashAttribute("message", "삭제했습니다. 사진의 원본은 남아 있어요.");
        if (FROM_INBOX.equals(from)) {
            return "redirect:" + InboxReturn.url(session);
        }
        if (FROM_SEARCH.equals(from)) {
            return "redirect:/search#return";
        }
        if (screenshot.categoryId() != null) {
            return "redirect:/archive/categories/" + screenshot.categoryId();
        }
        return screenshot.later() ? "redirect:/archive/later" : "redirect:/archive";
    }

    /** 알려진 값만 받는다. 그 외에는 보관함에서 연 것으로 본다. */
    private static String origin(String from) {
        return FROM_SEARCH.equals(from) || FROM_INBOX.equals(from) ? from : null;
    }

    private static String detailUrl(Long id, String origin) {
        return "/archive/screenshots/" + id + (origin == null ? "" : "?from=" + origin);
    }
}
