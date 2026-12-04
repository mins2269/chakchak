package com.chakchak.controller;

import com.chakchak.dto.SearchResult;
import com.chakchak.security.LoginUser;
import com.chakchak.service.CategoryService;
import com.chakchak.service.SearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 검색 화면. 검색어가 주소와 접속 기록에 남지 않도록 POST의 본문으로만 받는다. */
@Controller
@RequestMapping("/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;
    private final CategoryService categoryService;

    @GetMapping
    public String page(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        return show(loginUser, "", null, SearchResult.notSearched(), model);
    }

    /** JavaScript 없이 보낸 검색 */
    @PostMapping
    public String submit(@AuthenticationPrincipal LoginUser loginUser, @RequestParam(defaultValue = "") String q,
                         @RequestParam(required = false) Long folder, Model model) {
        return show(loginUser, q, folder, searchService.search(loginUser.getId(), q, folder), model);
    }

    /** 입력하는 동안 결과 부분만 다시 읽는다. */
    @PostMapping("/results")
    public String results(@AuthenticationPrincipal LoginUser loginUser, @RequestParam(defaultValue = "") String q,
                          @RequestParam(required = false) Long folder, Model model) {
        model.addAttribute("result", searchService.search(loginUser.getId(), q, folder));
        return "fragments/search :: results(result=${result})";
    }

    private String show(LoginUser loginUser, String q, Long folder, SearchResult result, Model model) {
        model.addAttribute("q", q);
        model.addAttribute("folder", folder);
        model.addAttribute("folders", categoryService.findMine(loginUser.getId()));
        model.addAttribute("result", result);
        return "search";
    }
}
