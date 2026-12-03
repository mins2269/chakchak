package com.chakchak.controller;

import com.chakchak.dto.ScreenshotDetail;
import com.chakchak.security.LoginUser;
import com.chakchak.service.ArchiveService;
import com.chakchak.service.DeleteService;
import com.chakchak.service.ScreenshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/archive")
@RequiredArgsConstructor
public class ArchiveController {

    private final ArchiveService archiveService;
    private final ScreenshotService screenshotService;
    private final DeleteService deleteService;

    @GetMapping
    public String folders(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("archive", archiveService.folders(loginUser.getId()));
        model.addAttribute("summary", screenshotService.summarize(loginUser.getId()));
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
    public String detail(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model) {
        model.addAttribute("screenshot", archiveService.detail(loginUser.getId(), id));
        return "screenshot-detail";
    }

    @GetMapping("/screenshots/{id}/delete")
    public String confirmDelete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model) {
        model.addAttribute("screenshot", archiveService.detail(loginUser.getId(), id));
        return "screenshot-delete";
    }

    @PostMapping("/screenshots/{id}/delete")
    public String delete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         RedirectAttributes redirectAttributes) {
        // 지운 뒤에 돌아갈 폴더를 먼저 확인한다.
        ScreenshotDetail screenshot = archiveService.detail(loginUser.getId(), id);
        deleteService.delete(loginUser.getId(), id);
        redirectAttributes.addFlashAttribute("message", "삭제했습니다. 사진의 원본은 남아 있어요.");
        if (screenshot.categoryId() != null) {
            return "redirect:/archive/categories/" + screenshot.categoryId();
        }
        return screenshot.later() ? "redirect:/archive/later" : "redirect:/archive";
    }
}
