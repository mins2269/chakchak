// 로그아웃할 때 이 기기의 푸시 구독 주소를 함께 보내 서버가 이 기기의 구독만 지우게 한다.
(() => {
    const form = document.getElementById('logout-form');
    if (!form || !('serviceWorker' in navigator)) {
        return;
    }
    // 확인이 오래 걸려도 로그아웃은 한다.
    const TIMEOUT_MS = 2000;

    form.addEventListener('submit', async event => {
        event.preventDefault();
        form.querySelector('button').disabled = true;
        try {
            const endpoint = await Promise.race([
                currentEndpoint(),
                new Promise(resolve => setTimeout(resolve, TIMEOUT_MS))
            ]);
            if (endpoint) {
                form.elements.pushEndpoint.value = endpoint;
            }
        } finally {
            form.submit();
        }
    });

    async function currentEndpoint() {
        const registration = await navigator.serviceWorker.getRegistration('/');
        const subscription = await registration?.pushManager?.getSubscription();
        return subscription?.endpoint;
    }
})();
