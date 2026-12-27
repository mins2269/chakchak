// 폴더와 미정리의 선택 모드. '선택'을 누르면 사진을 눌러 고르고, 탭바 자리에 버튼을 둔다.
// 소유자 확인과 옮기기·삭제는 서버가 한다.
(() => {
    const start = document.getElementById('select-start');
    if (!start) {
        return;
    }
    const form = document.getElementById('select-form');
    const actions = document.getElementById('select-actions');
    const boxes = () => Array.from(form.querySelectorAll('input[name="item"]'));
    let selecting = false;

    // 문구는 서버의 ExpiryWarning과 같다.
    const deleting = count => `만료일이 있는 사진이 ${count}장 있어요. 삭제하면 만료 알림도 함께 사라져요.`;

    function update() {
        const chosen = boxes().filter(box => box.checked);
        const count = chosen.length;
        const expiries = chosen.filter(box => box.dataset.expiry === 'true').length;
        document.getElementById('select-count').textContent = String(count);
        document.getElementById('delete-heading').textContent = `${count}장을 삭제하시겠어요?`;
        const warning = document.getElementById('delete-warning');
        emphasize(warning, deleting(expiries), `${expiries}장`, '만료 알림');
        warning.hidden = expiries === 0;
        form.elements.deleteAck.value = String(expiries);
        if (form.elements.removeAck) {
            form.elements.removeAck.value = String(chosen.filter(box => box.dataset.alert === 'true').length);
            document.getElementById('remove-heading').textContent =
                count > 1 ? `${count}장을 폴더에서 빼시겠어요?` : '폴더에서 빼시겠어요?';
        }
        actions.querySelectorAll('.pick-action').forEach(button => button.disabled = count === 0);
    }

    function mode(on) {
        selecting = on;
        document.body.classList.toggle('selecting', on);
        actions.hidden = !on;
        start.textContent = on ? '취소' : '선택';
        boxes().forEach(box => box.checked = false);
        // 평소에는 체크박스가 아니라 사진을 여는 링크가 동작한다.
        boxes().forEach(box => box.tabIndex = on ? 0 : -1);
        update();
    }

    // 옮길 폴더의 알림이 꺼져 있고 만료일이 있는 사진을 골랐으면, 한 번 더 확인한다.
    const moveWarning = document.getElementById('move-warning');
    if (moveWarning) {
        const chips = document.querySelector('.move-chips');
        const reset = () => {
            moveWarning.hidden = true;
            chips.hidden = false;
            form.elements.moveAck.value = '0';
        };
        document.querySelector('[data-sheet-open="move-sheet"]').addEventListener('click', reset);
        chips.querySelectorAll('button').forEach(button => button.addEventListener('click', event => {
            const count = boxes().filter(box => box.checked && box.dataset.expiry === 'true').length;
            if (button.dataset.alert === 'true' || count === 0) {
                return;
            }
            event.preventDefault();
            form.elements.moveAck.value = String(count);
            emphasize(moveWarning.querySelector('p'),
                `만료일이 있는 사진이 ${count}장 있어요. 알림이 꺼진 폴더로 옮기면 알림을 받지 못해요. 만료일은 그대로 남아요.`,
                `${count}장`, '알림을 받지 못해요');
            const confirm = document.getElementById('move-confirm');
            confirm.value = button.value;
            confirm.textContent = `'${button.textContent.trim()}'(으)로 옮기기`;
            chips.hidden = true;
            moveWarning.hidden = false;
        }));
    }

    start.hidden = false;
    start.addEventListener('click', () => mode(!selecting));
    form.addEventListener('change', update);
    // 뒤로 가기로 돌아오면 선택 모드가 아닌 처음 모습으로 보여준다.
    window.addEventListener('pageshow', () => mode(false));
})();
