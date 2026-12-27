// 고치기: 알림 폴더에서만 만료일 칸을 보여주고, [완료] 전에 폴더와 제목을 확인한다. 서버도 다시 확인한다.
(() => {
    const form = document.getElementById('ai-edit');
    const error = form.querySelector('.alert');
    const today = () => new Date().toLocaleDateString('sv-SE', {timeZone: 'Asia/Seoul'});

    function refresh() {
        const chosen = form.querySelector('input[name="categoryId"]:checked');
        const alert = chosen !== null && chosen.dataset.alert === 'true';
        const field = form.querySelector('.expiry-field');
        field.hidden = !alert;
        const date = field.querySelector('input').value;
        form.querySelector('.past-date').hidden = !(alert && date !== '' && date < today());
    }

    form.addEventListener('change', refresh);
    form.addEventListener('submit', event => {
        // [나중에]는 비어 있어도 된다.
        if (event.submitter?.hasAttribute('formaction')) {
            return;
        }
        const message = !form.querySelector('input[name="categoryId"]:checked') ? '폴더를 골라 주세요.'
            : !form.elements.title.value.trim() ? '제목을 넣어 주세요.' : '';
        if (message) {
            event.preventDefault();
            error.textContent = message;
            error.hidden = false;
        }
    });
    refresh();
})();
