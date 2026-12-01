package com.chakchak.controller;

import com.chakchak.domain.InvalidCategoryNameException;
import com.chakchak.dto.CategoryNameRequest;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.DuplicateCategoryNameException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.support.RequestContextUtils;

@Controller
@RequestMapping("/categories")
@RequiredArgsConstructor
public class CategoryController {

    private static final String REDIRECT_LIST = "redirect:/categories";

    private final CategoryService categoryService;

    @GetMapping
    public String list(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("categories", categoryService.findMine(loginUser.getId()));
        return "categories";
    }

    @PostMapping
    public String add(@AuthenticationPrincipal LoginUser loginUser, @Valid CategoryNameRequest request) {
        categoryService.add(loginUser.getId(), request.name());
        return REDIRECT_LIST;
    }

    @PostMapping("/{id}/rename")
    public String rename(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id,
                         @Valid CategoryNameRequest request) {
        categoryService.rename(loginUser.getId(), id, request.name());
        return REDIRECT_LIST;
    }

    @GetMapping("/{id}/delete")
    public String confirmDelete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id, Model model) {
        model.addAttribute("category", categoryService.findOne(loginUser.getId(), id));
        return "category-delete";
    }

    @PostMapping("/{id}/delete")
    public String delete(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id) {
        categoryService.delete(loginUser.getId(), id);
        return REDIRECT_LIST;
    }

    @ExceptionHandler(InvalidCategoryNameException.class)
    public String invalidName(InvalidCategoryNameException e, HttpServletRequest request) {
        return redirectWithError(request, e.getMessage());
    }

    @ExceptionHandler(DuplicateCategoryNameException.class)
    public String duplicateName(HttpServletRequest request) {
        return redirectWithError(request, "이미 있는 카테고리 이름입니다.");
    }

    private String redirectWithError(HttpServletRequest request, String message) {
        RequestContextUtils.getOutputFlashMap(request).put("error", message);
        return REDIRECT_LIST;
    }
}
