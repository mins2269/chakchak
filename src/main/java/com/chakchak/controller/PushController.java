package com.chakchak.controller;

import com.chakchak.domain.InvalidPushSubscriptionException;
import com.chakchak.dto.ErrorResponse;
import com.chakchak.dto.PushSubscriptionRequest;
import com.chakchak.dto.PushTestResult;
import com.chakchak.security.LoginUser;
import com.chakchak.service.PushNotConfiguredException;
import com.chakchak.service.PushService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;

/** 알림 허용과 시험 알림 */
@Controller
@RequestMapping("/push")
@RequiredArgsConstructor
public class PushController {

    private final PushService pushService;

    @GetMapping
    public String page(@AuthenticationPrincipal LoginUser loginUser, Model model) {
        model.addAttribute("push", pushService.page(loginUser.getId()));
        return "push";
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ResponseBody
    public void subscribe(@AuthenticationPrincipal LoginUser loginUser,
                          @Valid @RequestBody PushSubscriptionRequest request) {
        pushService.subscribe(loginUser.getId(), request.endpoint(), request.p256dh(), request.auth());
    }

    @PostMapping("/test")
    @ResponseBody
    public PushTestResult test(@AuthenticationPrincipal LoginUser loginUser) {
        return pushService.sendTest(loginUser.getId());
    }

    @ExceptionHandler(InvalidPushSubscriptionException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    @ResponseBody
    public ErrorResponse invalidSubscription(InvalidPushSubscriptionException e) {
        return new ErrorResponse(e.getMessage());
    }

    @ExceptionHandler(PushNotConfiguredException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    @ResponseBody
    public ErrorResponse notConfigured(PushNotConfiguredException e) {
        return new ErrorResponse(e.getMessage());
    }

    /** 같은 기기의 구독 요청이 동시에 들어온 경우 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    @ResponseBody
    public ErrorResponse concurrentSubscription() {
        return new ErrorResponse("알림을 등록하지 못했어요. 다시 눌러 주세요.");
    }
}
