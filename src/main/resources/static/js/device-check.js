// 로그아웃하지 않고 계정을 바꾸면 이 기기의 알림 구독이 이전 계정에 남는다. 로그인 뒤의 화면(홈, 가입 직후 안내)에서
// 이 기기의 구독 주소를 보내, 다른 계정의 것이면 서버가 지우게 한다. 실패하면 다음에 이 화면을 열 때 다시 확인한다.
(async () => {
    if (!('serviceWorker' in navigator)) {
        return;
    }
    try {
        // 구독이 있는지만 본다. service worker를 새로 등록하거나 알림 허용을 묻지 않는다.
        const registration = await navigator.serviceWorker.getRegistration('/');
        const subscription = await registration?.pushManager?.getSubscription();
        if (!subscription) {
            return;
        }
        await fetch('/push/device-check', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                [document.querySelector('meta[name="_csrf_header"]').content]:
                    document.querySelector('meta[name="_csrf"]').content
            },
            credentials: 'same-origin',
            redirect: 'manual',
            // 바로 다른 화면으로 가도 요청은 마친다.
            keepalive: true,
            body: JSON.stringify({endpoint: subscription.endpoint})
        });
    } catch (error) {
        // 화면은 그대로 쓴다.
    }
})();
