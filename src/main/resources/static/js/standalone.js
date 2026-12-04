// 홈 화면 앱으로 연 사람에게는 첫 화면(랜딩) 대신 로그인 화면을 보여준다. 로그인한 사람에게는 서버가 홈을 보낸다.
// 화면을 그리기 전에 확인하도록 head에서 바로 실행한다.
if (window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true) {
    document.documentElement.classList.add('standalone');
    window.location.replace('/login');
}
