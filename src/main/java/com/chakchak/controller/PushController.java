package com.chakchak.controller;

import com.chakchak.domain.InvalidPushSubscriptionException;
import com.chakchak.dto.ErrorResponse;
import com.chakchak.dto.PushDeviceRequest;
import com.chakchak.dto.PushDeviceState;
import com.chakchak.dto.PushStatusRequest;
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

    /** 예전의 '알림 시험' 화면. 같은 기능이 알림 설정에 있다. */
    @GetMapping
    public String page() {
        return "redirect:/settings/notifications";
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ResponseBody
    public void subscribe(@AuthenticationPrincipal LoginUser loginUser,
                          @Valid @RequestBody PushSubscriptionRequest request) {
        pushService.subscribe(loginUser.getId(), request.endpoint(), request.p256dh(), request.auth());
    }

    @PostMapping("/status")
    @ResponseBody
    public PushDeviceState status(@AuthenticationPrincipal LoginUser loginUser,
                                  @Valid @RequestBody PushStatusRequest request) {
        return pushService.state(loginUser.getId(), request.endpoint());
    }

    /** 로그인 뒤의 화면이 보낸다. (device-check.js) 결과는 알려주지 않는다. */
    @PostMapping("/device-check")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @ResponseBody
    public void checkDevice(@AuthenticationPrincipal LoginUser loginUser,
                            @Valid @RequestBody PushDeviceRequest request) {
        pushService.releaseFromOthers(loginUser.getId(), request.endpoint());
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
