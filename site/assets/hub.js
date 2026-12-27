// 홈 화면에 추가해 둔 옛 퍼키 앱은 이 주소를 연다. 통합 페이지 대신 이사 안내를 보여준다.
if (window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true) {
    window.location.replace('/moved/');
}
