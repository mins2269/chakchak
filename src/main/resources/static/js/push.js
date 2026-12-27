// 알림 허용은 버튼을 눌렀을 때 요청하고, 구독 정보를 서버에 저장한다.
(() => {
    class ServerMessage extends Error {}

    const root = document.getElementById('push');
    if (!root) {
        return;
    }
    const enable = document.getElementById('push-enable');
    const test = document.getElementById('push-test');
    const status = document.getElementById('push-status');
    const csrfHeader = document.querySelector('meta[name="_csrf_header"]').content;
    const csrfToken = document.querySelector('meta[name="_csrf"]').content;

    if (!('serviceWorker' in navigator) || !('PushManager' in window) || !('Notification' in window)) {
        document.getElementById('push-unsupported').hidden = false;
        document.getElementById('push-guide').hidden = true;
        enable.disabled = true;
        return;
    }
    const registered = navigator.serviceWorker.register('/sw.js');
    registered.catch(() => show('알림 준비에 실패했어요. 새로고침해 주세요.'));
    refresh();

    enable.addEventListener('click', async () => {
        enable.disabled = true;
        try {
            // 아이폰은 버튼을 누른 직후에 요청해야 한다.
            const permission = await Notification.requestPermission();
            if (permission !== 'granted') {
                show('알림이 허용되지 않았어요. 기기 설정에서 허용한 뒤 다시 눌러 주세요.');
                return;
            }
            show('알림을 등록하는 중…');
            await registered;
            const subscription = await subscribe(await navigator.serviceWorker.ready);
            const {endpoint, keys} = subscription.toJSON();
            await post('/push/subscriptions', {endpoint, p256dh: keys.p256dh, auth: keys.auth});
            show('이 기기에서 알림을 받아요.');
        } catch (error) {
            show(reason(error, '알림을 등록하지 못했어요. 새로고침한 뒤 다시 눌러 주세요.'));
        } finally {
            enable.disabled = false;
            await refresh();
        }
    });

    test.addEventListener('click', async () => {
        test.disabled = true;
        show('보내는 중…');
        try {
            const result = await (await post('/push/test')).json();
            show(testMessage(result));
        } catch (error) {
            show(reason(error, '테스트 알림을 보내지 못했어요. 새로고침한 뒤 다시 눌러 주세요.'));
        } finally {
            test.disabled = false;
            // 만료돼 지운 기기가 있으면 수와 버튼이 바뀐다.
            await refresh();
        }
    });

    function testMessage({sent, expired, failed}) {
        if (failed > 0) {
            return sent > 0
                ? `테스트 알림을 보냈어요. ${failed}대에는 보내지 못했어요. 잠시 뒤 다시 눌러 주세요.`
                : '알림 서비스에 전달하지 못했어요. 잠시 뒤 다시 눌러 주세요.';
        }
        if (sent > 0) {
            return '테스트 알림을 보냈어요.';
        }
        return expired > 0
            ? '기기 등록이 만료돼 보내지 못했어요. 알림을 다시 허용해 주세요.'
            : '이 계정에 등록한 기기가 없어요. 먼저 알림을 허용해 주세요.';
    }

    // 서버에서 기기 수를 다시 읽고, 이 기기가 이미 등록돼 있으면 허용 버튼을 잠근다.
    async function refresh() {
        try {
            const registration = await registered;
            const subscription = Notification.permission === 'granted'
                ? await registration.pushManager.getSubscription() : null;
            const current = subscription && sameKey(subscription) ? subscription.endpoint : null;
            const state = await (await post('/push/status', {endpoint: current})).json();
            document.getElementById('push-count').textContent = state.deviceCount;
            enable.disabled = state.registered;
            enable.textContent = state.registered ? '이 기기에서 알림을 받고 있어요' : '이 기기에서 알림 허용';
        } catch (error) {
            // 읽지 못하면 화면의 값을 그대로 둔다. 버튼은 누를 수 있다.
        }
    }

    function sameKey(subscription) {
        const key = decode(root.dataset.publicKey);
        const current = new Uint8Array(subscription.options.applicationServerKey || []);
        return current.length === key.length && current.every((value, i) => value === key[i]);
    }

    // 브라우저가 낸 영어 오류는 보여주지 않는다. 서버의 안내만 그대로 쓴다.
    function reason(error, fallback) {
        if (error instanceof ServerMessage) {
            return error.message;
        }
        return navigator.onLine === false || error instanceof TypeError ? '인터넷 연결을 확인해 주세요.' : fallback;
    }

    async function subscribe(registration) {
        const key = decode(root.dataset.publicKey);
        const existing = await registration.pushManager.getSubscription();
        if (existing) {
            if (sameKey(existing)) {
                return existing;
            }
            // 서버의 키가 바뀌었으면 새로 구독한다.
            await existing.unsubscribe();
        }
        return registration.pushManager.subscribe({userVisibleOnly: true, applicationServerKey: key});
    }

    async function post(url, body) {
        const headers = {[csrfHeader]: csrfToken, 'Accept': 'application/json'};
        if (body) {
            headers['Content-Type'] = 'application/json';
        }
        const response = await fetch(url, {
            method: 'POST', headers, credentials: 'same-origin', redirect: 'manual',
            body: body ? JSON.stringify(body) : undefined
        });
        if (!response.ok) {
            const error = await response.json().catch(() => null);
            throw new ServerMessage(error?.message || '요청하지 못했어요. 새로고침해 주세요.');
        }
        return response;
    }

    function decode(base64Url) {
        const base64 = base64Url.replace(/-/g, '+').replace(/_/g, '/');
        const binary = atob(base64 + '='.repeat((4 - base64.length % 4) % 4));
        return Uint8Array.from(binary, c => c.charCodeAt(0));
    }

    function show(message) {
        status.textContent = message;
    }
})();
