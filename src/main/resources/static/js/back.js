// '‹ 검색', '‹ 알림': 그 화면에서 바로 왔으면 뒤로 가기로 돌아가 보던 모습을 그대로 보여준다.
// 아니면(상세에서 저장한 뒤 등) 링크가 그 화면을 연다. data-back은 그 화면의 경로다.
document.querySelectorAll('[data-back]').forEach(link => link.addEventListener('click', event => {
    if (history.length > 1 && document.referrer && new URL(document.referrer).pathname === link.dataset.back) {
        event.preventDefault();
        history.back();
    }
}));
