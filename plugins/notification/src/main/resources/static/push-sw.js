// 웹 푸시를 받아 알림으로 띄우는 서비스 워커. navigator.serviceWorker.register('/push-sw.js')로 등록한다
self.addEventListener('push', event => {
  const { title, body, link } = event.data.json();
  event.waitUntil(self.registration.showNotification(title, { body, data: { link } }));
});

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const url = new URL(event.notification.data.link || '/', self.location.origin);
  if (url.origin === self.location.origin) {
    event.waitUntil(self.clients.openWindow(url.href));
  }
});
