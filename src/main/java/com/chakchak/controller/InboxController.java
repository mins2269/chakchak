package com.chakchak.controller;

import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.InvalidDraftException;
import com.chakchak.domain.Screenshot;
import com.chakchak.dto.ScreenshotDetail;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.ExpiryNotAvailableException;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.InboxService;
import com.chakchak.service.NotUsableException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.Set;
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

/** 알림 탭, 확인 필요의 만료일 지정, 사용 완료 */
@Controller
@RequestMapping("/notifications")
@RequiredArgsConstructor
public class InboxController {

    private static final String REDIRECT = "redirect:/notifications";
    private static final String NOT_AVAILABLE = "알림이 켜진 폴더의 스크린샷만 만료일을 지정할 수 있어요.";

    private final TabGuide tabGuide;
    private final InboxService inboxService;
    private final ArchiveService archiveService;
    private final ExpiryService expiryService;

    @GetMapping
    public String inbox(@AuthenticationPrincipal LoginUser loginUser,
                        @RequestParam(defaultValue = "") Set<String> all,
                        HttpServletRequest request, HttpServletResponse response, Model model) {
        model.addAttribute("inbox", inboxService.open(loginUser.getId(), all, today()));
        tabGuide.show(GuideTab.NOTIFICATIONS, loginUser.getId(), request, response, model);
        return "notifications";
    }

    @GetMapping("/{id}/expiry")
    public String expiry(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model,
                         RedirectAttributes redirectAttributes) {
        ScreenshotDetail screenshot = archiveService.detail(loginUser.getId(), id);
        if (screenshot.expiry() == null) {
            redirectAttributes.addFlashAttribute("error", NOT_AVAILABLE);
            return REDIRECT;
        }
        model.addAttribute("screenshot", screenshot);
        return "notification-expiry";
    }

    @PostMapping("/{id}/expiry")
    public String chooseExpiry(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                               @RequestParam ExpiryChoice choice,
                               @RequestParam(required = false)
                               @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                               RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("message",
                    expiryService.choose(loginUser.getId(), id, new ExpirySelection(choice, date)));
        } catch (InvalidDraftException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
            return "redirect:/notifications/" + id + "/expiry";
        } catch (ExpiryNotAvailableException e) {
            redirectAttributes.addFlashAttribute("error", NOT_AVAILABLE);
        }
        return REDIRECT;
    }

    /** 사용 완료의 확인창 */
    @GetMapping("/{id}/used")
    public String confirmUsed(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model,
                              RedirectAttributes redirectAttributes) {
        try {
            model.addAttribute("name", inboxService.usableName(loginUser.getId(), id, today()));
        } catch (NotUsableException e) {
            return notUsable(redirectAttributes);
        }
        model.addAttribute("id", id);
        return "notification-used";
    }

    @PostMapping("/{id}/used")
    public String used(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                       RedirectAttributes redirectAttributes) {
        try {
            inboxService.markUsed(loginUser.getId(), id, today());
        } catch (NotUsableException e) {
            return notUsable(redirectAttributes);
        }
        redirectAttributes.addFlashAttribute("message", "사용 완료했어요. 이 항목의 알림은 멈춰요.");
        return REDIRECT;
    }

    private String notUsable(RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("error", "이미 처리했거나 사용 완료할 수 없는 항목이에요.");
        return REDIRECT;
    }

    private static LocalDate today() {
        return LocalDate.now(Screenshot.ZONE);
    }
}
