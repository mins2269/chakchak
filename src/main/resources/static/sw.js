// 웹 푸시를 받아 알림으로 보여준다. 화면은 캐시하지 않는다.
self.addEventListener('push', event => {
    let message = {};
    try {
        message = event.data ? event.data.json() : {};
    } catch (error) {
        // 읽지 못해도 알림은 보여준다. (아이폰은 알림 없는 푸시를 허용하지 않는다)
    }
    event.waitUntil(self.registration.showNotification(message.title || '착착', {
        body: message.body || '',
        icon: '/icons/icon-192-v2.png',
        data: {url: message.url || '/'}
    }));
});

self.addEventListener('notificationclick', event => {
    event.notification.close();
    const target = new URL(event.notification.data?.url || '/', self.location.origin);
    // 이 서비스의 주소만 연다.
    const url = target.origin === self.location.origin ? target.href : self.location.origin + '/';
    event.waitUntil(self.clients.openWindow(url));
});
