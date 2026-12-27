// 홈 화면 앱(standalone)으로 열렸는지 보여준다.
document.getElementById('mode').textContent =
    window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true
        ? '홈 화면 앱' : '브라우저';
