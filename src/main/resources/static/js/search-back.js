// 검색 결과에서 바로 왔으면 뒤로 가기로 돌아간다. 아니면(상세에서 저장한 뒤) 링크가 검색 화면을 연다.
document.getElementById('search-back').addEventListener('click', event => {
    if (history.length > 1 && document.referrer && new URL(document.referrer).pathname === '/search') {
        event.preventDefault();
        history.back();
    }
});
