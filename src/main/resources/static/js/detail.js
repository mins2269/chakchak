// 사진 정보의 폴더 이동: 만료일이 있는데 알림이 꺼진 폴더를 고르면 한 번 더 확인한다.
(() => {
    const form = document.getElementById('move-form');
    const warning = document.getElementById('move-warning');
    const chips = form.querySelector('.move-chips');

    document.querySelector('[data-sheet-open="move-sheet"]').addEventListener('click', () => {
        warning.hidden = true;
        chips.hidden = false;
        form.elements.moveAck.value = '0';
    });
    chips.querySelectorAll('button').forEach(button => button.addEventListener('click', event => {
        if (form.dataset.pending !== 'true' || button.dataset.alert === 'true') {
            return;
        }
        event.preventDefault();
        if (!form.reportValidity()) {
            return;
        }
        form.elements.moveAck.value = '1';
        const confirm = document.getElementById('move-confirm');
        confirm.value = button.value;
        confirm.textContent = `'${button.textContent.trim()}'(으)로 옮기기`;
        chips.hidden = true;
        warning.hidden = false;
    }));
})();
