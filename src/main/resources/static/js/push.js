// 알림 허용은 버튼을 눌렀을 때 요청하고, 구독 정보를 서버에 저장한다.
(() => {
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
        enable.disabled = true;
        return;
    }
    const registered = navigator.serviceWorker.register('/sw.js');
    registered.catch(() => show('알림 준비에 실패했어요. 새로고침해 주세요.'));

    enable.addEventListener('click', async () => {
        enable.disabled = true;
        document.getElementById('push-guide').hidden = false;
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
            show(error.message || '알림을 등록하지 못했어요.');
        } finally {
            enable.disabled = false;
        }
    });

    test.addEventListener('click', async () => {
        test.disabled = true;
        show('보내는 중…');
        try {
            const result = await (await post('/push/test')).json();
            if (result.sent + result.expired + result.failed === 0) {
                show('이 계정에 등록한 기기가 없어요. 먼저 알림을 허용해 주세요.');
            } else {
                show(`보냄 ${result.sent}대, 만료돼 지움 ${result.expired}대, 실패 ${result.failed}대`);
            }
        } catch (error) {
            show(error.message || '보내지 못했어요.');
        } finally {
            test.disabled = false;
        }
    });

    async function subscribe(registration) {
        const key = decode(root.dataset.publicKey);
        const existing = await registration.pushManager.getSubscription();
        if (existing) {
            const current = new Uint8Array(existing.options.applicationServerKey || []);
            if (current.length === key.length && current.every((value, i) => value === key[i])) {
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
            throw new Error(error?.message || '요청하지 못했어요. 새로고침해 주세요.');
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
