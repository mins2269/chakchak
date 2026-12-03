package com.chakchak.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** 하단 탭 중 아직 기능이 없는 임시 화면. 알림 탭과 설정을 만들 때 대신한다. */
@Controller
public class TabController {

    @GetMapping("/notifications")
    public String notifications() {
        return "notifications";
    }

    @GetMapping("/settings")
    public String settings() {
        return "settings";
    }
}
