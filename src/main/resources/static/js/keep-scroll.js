// 가운데 영역만 스크롤하는 화면은 브라우저가 위치를 되살리지 않는다.
// 뒤로 가기로 돌아오거나 주소 끝의 #return으로 돌아오면 보던 위치를 되살린다. 오류를 알릴 때는 맨 위에 둔다.
(() => {
    const main = document.querySelector('main');
    const key = `scroll:${location.pathname}`;
    window.addEventListener('pagehide', () => {
        try {
            sessionStorage.setItem(key, String(main.scrollTop));
        } catch (error) {
            // 저장하지 못해도 화면은 그대로 쓴다.
        }
    });
    const returning = location.hash === '#return';
    if (returning) {
        history.replaceState(history.state, '', location.pathname + location.search);
    }
    if (performance.getEntriesByType('navigation')[0]?.type === 'back_forward'
            || (returning && !main.querySelector('.alert'))) {
        try {
            main.scrollTop = Number(sessionStorage.getItem(key) || 0);
        } catch (error) {
            // 처음 위치에서 시작한다.
        }
    }
})();
