// 뒤로 가기로 돌아오면 브라우저가 보관한 이전 화면 대신 새로 불러온다.
window.addEventListener('pageshow', event => {
    if (event.persisted) {
        location.reload();
    }
});
