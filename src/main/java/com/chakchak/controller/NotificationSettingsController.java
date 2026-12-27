package com.chakchak.controller;

import com.chakchak.domain.InvalidNotifyDaysException;
import com.chakchak.domain.Screenshot;
import com.chakchak.dto.NotificationSettings;
import jakarta.servlet.http.HttpSession;
import java.time.LocalDate;
import com.chakchak.security.LoginUser;
import com.chakchak.service.NotificationSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 알림 설정: 폴더별 켜기·끄기, 알림 일수, 이 기기의 알림 허용 */
@Controller
@RequestMapping("/settings/notifications")
@RequiredArgsConstructor
public class NotificationSettingsController {

    private static final String REDIRECT = "redirect:/settings/notifications";

    private static final String FROM = "notifySettingsFrom";

    private final NotificationSettingsService settingsService;

    @GetMapping
    public String page(@AuthenticationPrincipal LoginUser loginUser,
                       @RequestParam(required = false) String from, HttpSession session, Model model) {
        // 뒤로 가기와 선택한 탭은 열어 온 곳을 따른다. 저장한 뒤에는 주소에 from이 없어 세션에 둔다.
        if (from != null) {
            session.setAttribute(FROM, from);
        }
        model.addAttribute("fromInbox", "notifications".equals(session.getAttribute(FROM)));
        model.addAttribute("fromArchive", "archive".equals(session.getAttribute(FROM)));
        NotificationSettings settings = settingsService.view(loginUser.getId());
        model.addAttribute("settings", settings);
        // 예시는 12월 31일에 만료되는 것으로 계산한다.
        LocalDate example = LocalDate.of(LocalDate.now(Screenshot.ZONE).getYear(), 12, 31);
        model.addAttribute("exampleExpiry", example);
        model.addAttribute("exampleAlert", example.minusDays(settings.notifyDays()));
        return "notify-settings";
    }

    @PostMapping("/folders/{id}")
    public String folder(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @RequestParam boolean enabled, RedirectAttributes redirectAttributes) {
        String name = settingsService.changeFolderAlert(loginUser.getId(), id, enabled);
        redirectAttributes.addFlashAttribute("notice", enabled
                ? name + " 알림을 켰어요. 등록하지 않은 기존 항목은 확인 필요에 넣었어요."
                : name + " 알림을 껐어요. 저장한 날짜는 보관해요.");
        return REDIRECT;
    }

    @PostMapping("/days")
    public String days(@AuthenticationPrincipal LoginUser loginUser,
                       @RequestParam(defaultValue = "") String days, RedirectAttributes redirectAttributes) {
        try {
            settingsService.changeNotifyDays(loginUser.getId(), parse(days));
            redirectAttributes.addFlashAttribute("message", "알림 일수를 저장했어요.");
        } catch (InvalidNotifyDaysException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return REDIRECT;
    }

    private static int parse(String value) {
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            throw new InvalidNotifyDaysException();
        }
    }
}
