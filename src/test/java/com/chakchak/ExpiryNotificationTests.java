package com.chakchak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.chakchak.domain.Category;
import com.chakchak.domain.ExpiryChoice;
import com.chakchak.domain.ExpirySelection;
import com.chakchak.domain.NotificationLog;
import com.chakchak.domain.NotificationStatus;
import com.chakchak.domain.Screenshot;
import com.chakchak.domain.User;
import com.chakchak.push.PushOutcome;
import com.chakchak.repository.CategoryRepository;
import com.chakchak.repository.NotificationLogRepository;
import com.chakchak.repository.PushSubscriptionRepository;
import com.chakchak.repository.UserRepository;
import com.chakchak.security.LoginUser;
import com.chakchak.service.AiConsentService;
import com.chakchak.service.AlertRegisteredEvent;
import com.chakchak.service.DeleteService;
import com.chakchak.service.ExpiryNotificationService;
import com.chakchak.service.ExpiryService;
import com.chakchak.service.NotificationSettingsService;
import com.chakchak.service.PushService;
import com.chakchak.service.UserService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/** 만료 알림의 대상, 시점, 발송 기록. 알림 일수는 기본 3일이다. */
@RecordApplicationEvents
class ExpiryNotificationTests extends IntegrationTest {

    /** 한국 시간 2026-12-10 09:00 */
    private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);
    private static final String PHONE = "https://web.push.apple.com/phone-token";
    private static final String LAPTOP = "https://fcm.googleapis.com/fcm/send/laptop-token";

    @Autowired UserService userService;
    @Autowired ExpiryNotificationService notificationService;
    @Autowired ExpiryService expiryService;
    @Autowired NotificationSettingsService settingsService;
    @Autowired PushService pushService;
    @Autowired DeleteService deleteService;
    @Autowired UserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired NotificationLogRepository logRepository;
    @Autowired PushSubscriptionRepository subscriptionRepository;
    @Autowired ApplicationEvents events;
    @Autowired AiConsentService aiConsentService;

    LoginUser me;
    int sequence;

    @BeforeEach
    void setUp() {
        userService.signUp("sub-" + "me@example.com", "me@example.com");
        me = (LoginUser) userDetailsService.loadUserByUsername("me@example.com");
        when(pushSender.isConfigured()).thenReturn(true);
        when(pushSender.send(any(), anyString())).thenReturn(PushOutcome.SENT);
    }

    @Test
    void 아침_발송은_알림_일수_안의_항목을_한_번만_보낸다() {
        subscribe(PHONE);
        Screenshot onDay = registered("쿠폰", TODAY.plusDays(3));
        Screenshot lastDay = registered("쿠폰", TODAY);
        registered("쿠폰", TODAY.plusDays(4));
        registered("쿠폰", TODAY.minusDays(1));
        registered("공부", TODAY.plusDays(1));
        screenshot().confirmExpiry(TODAY.plusDays(1)); // 정리하지 않은 항목

        notificationService.sendDue(NOW);
        notificationService.sendDue(NOW);

        assertThat(logRepository.findAll()).extracting(record -> record.getScreenshot().getId())
                .containsExactlyInAnyOrder(onDay.getId(), lastDay.getId());
        assertThat(logRepository.findAll()).allSatisfy(record -> {
            assertThat(record.getStatus()).isEqualTo(NotificationStatus.SENT);
            assertThat(record.getSentAt()).isEqualTo(NOW);
        });
        verify(pushSender, times(2)).send(any(), anyString());
        // 제목 대신 폴더 이름과 만료일(월/일)
        verify(pushSender).send(any(), argThat(payload -> payload.contains(
                "\"body\":\"쿠폰 만료 3일 전이에요 (" + monthDay(TODAY.plusDays(3)) + ")\"")
                && payload.contains("/archive/screenshots/" + onDay.getId())));
        verify(pushSender).send(any(), argThat(payload -> payload.contains(
                "쿠폰 오늘 만료돼요 (" + monthDay(TODAY) + ")")));
    }

    @Test
    void 등록_직후에는_남은_날이_알림_일수보다_짧을_때만_보낸다() {
        subscribe(PHONE);
        Screenshot shorter = registered("쿠폰", TODAY.plusDays(2));
        Screenshot same = registered("쿠폰", TODAY.plusDays(3));

        notificationService.sendImmediately(List.of(shorter.getId(), same.getId()), NOW);

        assertThat(logRepository.findAll()).extracting(record -> record.getScreenshot().getId())
                .containsExactly(shorter.getId());
    }

    @Test
    void 날짜를_바꾸면_새로_보내고_이미_보낸_날짜는_다시_보내지_않는다() {
        subscribe(PHONE);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));
        notificationService.sendDue(NOW);

        screenshot.confirmExpiry(TODAY.plusDays(2));
        notificationService.sendDue(NOW);
        screenshot.confirmExpiry(TODAY.plusDays(1));
        userRepository.findById(me.getId()).orElseThrow().changeNotifyDays(30);
        notificationService.sendDue(NOW);

        assertThat(logRepository.findAll()).extracting(NotificationLog::getTargetExpiryDate)
                .containsExactlyInAnyOrder(TODAY.plusDays(1), TODAY.plusDays(2));
        verify(pushSender, times(2)).send(any(), anyString());
    }

    @Test
    void 구독이_없거나_키가_없으면_기록을_만들지_않고_나중에_보낼_수_있다() {
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));
        notificationService.sendDue(NOW);
        subscribe(PHONE);
        when(pushSender.isConfigured()).thenReturn(false);
        notificationService.sendDue(NOW);
        assertThat(logRepository.findAll()).isEmpty();

        when(pushSender.isConfigured()).thenReturn(true);
        notificationService.sendDue(NOW);

        assertThat(logRepository.findAllByScreenshotId(screenshot.getId())).hasSize(1);
    }

    @Test
    void 한_기기라도_성공하면_보낸_것이고_만료된_구독은_지운다() {
        subscribe(PHONE);
        subscribe(LAPTOP);
        when(pushSender.send(argThat(device -> device != null && device.endpoint().equals(PHONE)), anyString()))
                .thenReturn(PushOutcome.EXPIRED);
        registered("쿠폰", TODAY.plusDays(1));

        notificationService.sendDue(NOW);

        assertThat(logRepository.findAll()).extracting(NotificationLog::getStatus)
                .containsExactly(NotificationStatus.SENT);
        assertThat(subscriptionRepository.countByUserId(me.getId())).isEqualTo(1);
    }

    @Test
    void 모든_구독이_만료면_기록을_지우고_실패면_기록을_남긴다() {
        subscribe(PHONE);
        when(pushSender.send(any(), anyString())).thenReturn(PushOutcome.FAILED);
        registered("쿠폰", TODAY.plusDays(1));
        notificationService.sendDue(NOW);
        assertThat(logRepository.findAll()).singleElement().satisfies(record -> {
            assertThat(record.getStatus()).isEqualTo(NotificationStatus.FAILED);
            assertThat(record.getSentAt()).isNull();
        });

        when(pushSender.send(any(), anyString())).thenReturn(PushOutcome.EXPIRED);
        Screenshot other = registered("쿠폰", TODAY.plusDays(2));
        notificationService.sendDue(NOW);

        assertThat(logRepository.findAllByScreenshotId(other.getId())).isEmpty();
        assertThat(subscriptionRepository.countByUserId(me.getId())).isZero();
    }

    @Test
    void 알림을_끈_폴더는_보내지_않고_스크린샷을_지우면_기록도_지운다() {
        subscribe(PHONE);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));
        settingsService.changeFolderAlert(me.getId(), category("쿠폰").getId(), false);
        notificationService.sendDue(NOW);
        verify(pushSender, never()).send(any(), anyString());

        settingsService.changeFolderAlert(me.getId(), category("쿠폰").getId(), true);
        notificationService.sendDue(NOW);
        deleteService.delete(me.getId(), screenshot.getId());

        assertThat(logRepository.findAll()).isEmpty();
    }

    @Test
    void 상세에서_등록하거나_폴더_알림을_켜면_바로_보낼지_확인하도록_알린다() {
        Screenshot screenshot = screenshot();
        screenshot.organize(category("쿠폰"));

        expiryService.choose(me.getId(), screenshot.getId(), new ExpirySelection(ExpiryChoice.REGISTER, TODAY));
        expiryService.choose(me.getId(), screenshot.getId(), new ExpirySelection(ExpiryChoice.CHECK_LATER, null));
        settingsService.changeFolderAlert(me.getId(), category("쿠폰").getId(), true);

        assertThat(events.stream(AlertRegisteredEvent.class)).extracting(AlertRegisteredEvent::screenshotIds)
                .containsExactly(List.of(screenshot.getId()), List.of(screenshot.getId()));
    }

    @Test
    void 등록_직후_발송은_실패한_기기에만_두_번까지_다시_보낸다() {
        subscribe(PHONE);
        subscribe(LAPTOP);
        sendTo(PHONE, PushOutcome.SENT);
        sendTo(LAPTOP, PushOutcome.FAILED);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));

        notificationService.sendImmediately(List.of(screenshot.getId()), NOW);
        notificationService.sendImmediately(List.of(screenshot.getId()), NOW);
        notificationService.sendDue(NOW);

        verifySends(PHONE, 1);
        verifySends(LAPTOP, 3);
        assertThat(logRepository.findAll()).singleElement().satisfies(record -> {
            assertThat(record.getAttemptCount()).isEqualTo(3);
            assertThat(record.getStatus()).isEqualTo(NotificationStatus.SENT);
        });
    }

    @Test
    void 재시도에서_성공하면_멈추고_끝까지_실패하면_실패로_남긴다() {
        subscribe(PHONE);
        sendTo(PHONE, PushOutcome.FAILED, PushOutcome.SENT);
        Screenshot recovered = registered("쿠폰", TODAY.plusDays(1));
        notificationService.sendImmediately(List.of(recovered.getId()), NOW);
        assertThat(logRepository.findAllByScreenshotId(recovered.getId())).singleElement().satisfies(record -> {
            assertThat(record.getAttemptCount()).isEqualTo(2);
            assertThat(record.getStatus()).isEqualTo(NotificationStatus.SENT);
        });
        verifySends(PHONE, 2);

        sendTo(PHONE, PushOutcome.FAILED);
        Screenshot lost = registered("쿠폰", TODAY.plusDays(2));
        notificationService.sendImmediately(List.of(lost.getId()), NOW);
        notificationService.sendDue(NOW);

        assertThat(logRepository.findAllByScreenshotId(lost.getId())).singleElement().satisfies(record -> {
            assertThat(record.getAttemptCount()).isEqualTo(3);
            assertThat(record.getStatus()).isEqualTo(NotificationStatus.FAILED);
        });
        verifySends(PHONE, 5);
    }

    @Test
    void 구독이_만료된_기기는_다시_보내지_않는다() {
        subscribe(PHONE);
        subscribe(LAPTOP);
        sendTo(PHONE, PushOutcome.EXPIRED);
        sendTo(LAPTOP, PushOutcome.FAILED, PushOutcome.EXPIRED);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));

        notificationService.sendImmediately(List.of(screenshot.getId()), NOW);

        verifySends(PHONE, 1);
        verifySends(LAPTOP, 2);
        // 남은 구독이 없으면 다시 구독했을 때 보낼 수 있게 기록을 지운다.
        assertThat(logRepository.findAll()).isEmpty();
    }

    @Test
    void 아침_발송은_다시_보내지_않는다() {
        subscribe(PHONE);
        sendTo(PHONE, PushOutcome.FAILED);
        registered("쿠폰", TODAY.plusDays(1));

        notificationService.sendDue(NOW);

        verifySends(PHONE, 1);
        assertThat(logRepository.findAll()).extracting(NotificationLog::getAttemptCount).containsExactly(1);
    }

    @Test
    void 사용_완료하면_다시_보내지_않는다() {
        assertStopped(screenshot -> screenshot.markUsed(TODAY, NOW));
    }

    @Test
    void 알림을_끄면_다시_보내지_않는다() {
        assertStopped(screenshot -> settingsService.changeFolderAlert(me.getId(), category("쿠폰").getId(), false));
    }

    @Test
    void 삭제하면_다시_보내지_않고_기록도_없다() {
        assertStopped(screenshot -> deleteService.delete(me.getId(), screenshot.getId()));
        assertThat(logRepository.findAll()).isEmpty();
    }

    @Test
    void 만료일을_바꾸면_예전_날짜는_다시_보내지_않는다() {
        assertStopped(screenshot -> screenshot.confirmExpiry(TODAY.plusDays(2)));
    }

    @Test
    void 로그아웃해_구독이_없어진_기기에는_다시_보내지_않는다() {
        assertStopped(screenshot -> pushService.removeDevice(me.getId(), PHONE));
    }

    @Test
    void AI_동의를_철회해도_확인한_만료일의_알림은_다시_보낸다() {
        userRepository.findById(me.getId()).orElseThrow().agreeToAi(NOW);
        subscribe(PHONE);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));
        when(pushSender.send(any(), anyString())).thenAnswer(call -> {
            aiConsentService.withdraw(me.getId());
            return PushOutcome.FAILED;
        }).thenReturn(PushOutcome.SENT);

        notificationService.sendImmediately(List.of(screenshot.getId()), NOW);

        verifySends(PHONE, 2);
        assertThat(logRepository.findAll()).extracting(NotificationLog::getStatus)
                .containsExactly(NotificationStatus.SENT);
    }

    /** 첫 전송이 실패하는 동안 change가 일어나면 더 보내지 않는다. */
    private void assertStopped(Consumer<Screenshot> change) {
        subscribe(PHONE);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));
        when(pushSender.send(any(), anyString())).thenAnswer(call -> {
            change.accept(screenshot);
            return PushOutcome.FAILED;
        });

        notificationService.sendImmediately(List.of(screenshot.getId()), NOW);

        verifySends(PHONE, 1);
    }

    @Test
    void 다른_계정이_쓰게_된_기기에는_만료_알림을_보내지_않고_다시_허용하면_보낸다() {
        userService.signUp("sub-" + "next@example.com", "next@example.com");
        Long next = ((LoginUser) userDetailsService.loadUserByUsername("next@example.com")).getId();
        subscribe(PHONE);
        Screenshot screenshot = registered("쿠폰", TODAY.plusDays(1));

        pushService.releaseFromOthers(next, PHONE);
        notificationService.sendDue(NOW);

        verify(pushSender, never()).send(any(), anyString());
        // 보낼 기기가 없으면 기록도 없어, 원래 계정이 다시 허용하면 보낼 수 있다.
        assertThat(logRepository.findAll()).isEmpty();
        subscribe(PHONE);
        pushService.releaseFromOthers(me.getId(), PHONE);
        notificationService.sendDue(NOW);
        verify(pushSender).send(any(), argThat(payload ->
                payload.contains("\"url\":\"/archive/screenshots/" + screenshot.getId() + "\"")));
    }

    private void sendTo(String endpoint, PushOutcome first, PushOutcome... next) {
        doReturn(first, (Object[]) next).when(pushSender)
                .send(argThat(device -> device != null && device.endpoint().equals(endpoint)), anyString());
    }

    private void verifySends(String endpoint, int count) {
        verify(pushSender, times(count))
                .send(argThat(device -> device != null && device.endpoint().equals(endpoint)), anyString());
    }

    private void subscribe(String endpoint) {
        pushService.subscribe(me.getId(), endpoint,
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[65]),
                Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]));
    }

    private Screenshot registered(String folder, LocalDate expiry) {
        Screenshot screenshot = screenshot();
        screenshot.organize(category(folder));
        screenshot.confirmExpiry(expiry);
        return screenshot;
    }

    private Screenshot screenshot() {
        int number = ++sequence;
        User user = userRepository.findById(me.getId()).orElseThrow();
        return screenshotRepository.saveAndFlush(Screenshot.upload(user, "notify-" + number + ".png", "image/png",
                "notify-" + number, null, NOW.plusSeconds(number)));
    }

    private Category category(String name) {
        return categoryRepository.findAllByUserIdOrderById(me.getId()).stream()
                .filter(category -> category.getName().equals(name)).findFirst().orElseThrow();
    }

    private static String monthDay(java.time.LocalDate date) {
        return date.format(java.time.format.DateTimeFormatter.ofPattern("MM/dd"));
    }
}
