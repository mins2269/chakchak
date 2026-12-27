// 사진 고르기: 직접 정리하기와 미정리 화면. 고른 장수에 따라 버튼 이름을 바꾸고 삭제 확인창을 채운다.
(() => {
    const form = document.getElementById('pick-form');
    if (!form) {
        return;
    }
    const boxes = Array.from(form.querySelectorAll('input[name="pick"]:not(:disabled)'));
    const go = document.getElementById('pick-go');
    const remove = document.getElementById('pick-delete');
    const limit = document.getElementById('pick-limit');
    const chosen = () => boxes.filter(box => box.checked);

    function update() {
        const count = chosen().length;
        const target = count || boxes.length;
        go.textContent = count ? `${Math.min(count, 50)}장 정리하기` : `${Math.min(boxes.length, 50)}장 모두 정리하기`;
        go.disabled = boxes.length === 0;
        remove.hidden = count === 0;
        remove.textContent = `선택한 ${count}장 삭제`;
        limit.hidden = target <= 50;
    }

    form.addEventListener('change', update);

    remove.addEventListener('click', () => {
        const picked = chosen();
        document.getElementById('delete-heading').textContent = `${picked.length}장을 삭제하시겠어요?`;
        const pending = picked.filter(box => box.dataset.pending === 'true').length;
        const warning = document.getElementById('delete-warning');
        warning.hidden = pending === 0;
        emphasize(warning, `만료일이 있는 사진이 ${pending}장 있어요. 삭제하면 만료 알림도 함께 사라져요.`,
            `${pending}장`, '만료 알림');
        const deleteForm = document.getElementById('delete-form');
        deleteForm.elements.deleteAck.value = String(pending);
        document.getElementById('delete-items').replaceChildren(...picked.map(box => {
            const input = document.createElement('input');
            input.type = 'hidden';
            input.name = 'item';
            input.value = box.value;
            return input;
        }));
    });

    // 뒤로 가기로 돌아오면 남아 있는 체크에 맞춰 다시 그린다.
    window.addEventListener('pageshow', update);
    update();
})();
