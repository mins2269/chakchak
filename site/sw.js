// 옛 주소(chakchakstudio.com)에 남아 있는 퍼키의 service worker를 대신한다. (2단계부터 쓴다)
// 알림은 계속 받아 보여주고, 누르면 이사 안내를 연다. 화면은 캐시하지 않는다.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()));

self.addEventListener('push', event => {
    let message = {};
    try {
        message = event.data ? event.data.json() : {};
    } catch (error) {
        // 읽지 못해도 알림은 보여준다. (아이폰은 알림 없는 푸시를 허용하지 않는다)
    }
    event.waitUntil(self.registration.showNotification(message.title || '퍼키', {
        body: message.body || '',
        icon: '/icons/icon-192-v4.png'
    }));
});

self.addEventListener('notificationclick', event => {
    event.notification.close();
    event.waitUntil(self.clients.openWindow(self.location.origin + '/moved/'));
});
