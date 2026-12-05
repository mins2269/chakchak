// 폴더 안의 선택 모드. '선택'을 누르면 사진을 눌러 고르고, 탭바 자리에 두 버튼을 둔다.
// 소유자 확인과 옮기기·삭제는 서버가 한다.
(() => {
    const start = document.getElementById('select-start');
    if (!start) {
        return;
    }
    const form = document.getElementById('select-form');
    const normal = document.querySelector('.folder-bar');
    const header = document.getElementById('select-header');
    const actions = document.getElementById('select-actions');
    const boxes = () => Array.from(form.querySelectorAll('input[name="item"]'));

    // 문구는 서버의 ExpiryWarning과 같다.
    const removing = count => `만료일이 있는 사진이 ${count}장 있어요. 폴더에서 빼면 만료 알림을 받지 못해요. 만료일은 그대로 남아요.`;
    const deleting = count => `만료일이 있는 사진이 ${count}장 있어요. 삭제하면 만료 알림도 함께 사라져요.`;
    let alerts = 0;

    function update() {
        const chosen = boxes().filter(box => box.checked);
        const count = chosen.length;
        alerts = chosen.filter(box => box.dataset.alert === 'true').length;
        const expiries = chosen.filter(box => box.dataset.expiry === 'true').length;
        document.getElementById('select-count').textContent = String(count);
        document.getElementById('delete-count').textContent = String(count);
        const deleteWarning = document.getElementById('delete-warning');
        deleteWarning.textContent = deleting(expiries);
        deleteWarning.hidden = expiries === 0;
        form.elements.deleteAck.value = String(expiries);
        form.elements.removeAck.value = String(alerts);
        const removeSheet = document.getElementById('remove-sheet');
        if (removeSheet) {
            document.getElementById('remove-count').textContent = String(count);
            document.getElementById('remove-warning').textContent = removing(alerts);
        }
        actions.querySelectorAll('.pick-action').forEach(button => button.disabled = count === 0);
    }

    function mode(selecting) {
        document.body.classList.toggle('selecting', selecting);
        normal.hidden = selecting;
        header.hidden = !selecting;
        actions.hidden = !selecting;
        boxes().forEach(box => box.checked = false);
        update();
    }

    start.hidden = false;
    start.addEventListener('click', () => {
        mode(true);
        document.getElementById('select-cancel').focus({preventScroll: true});
    });
    document.getElementById('select-cancel').addEventListener('click', () => {
        mode(false);
        start.focus({preventScroll: true});
    });
    document.getElementById('select-all').addEventListener('click', () => {
        boxes().forEach(box => box.checked = true);
        update();
    });
    form.addEventListener('change', update);
    // 알림을 받지 못하게 되는 사진이 있을 때만 빼기 전에 확인한다.
    const remove = document.getElementById('remove-selected');
    if (remove) {
        remove.addEventListener('click', event => {
            if (alerts > 0) {
                event.preventDefault();
                document.getElementById('remove-sheet').dispatchEvent(new CustomEvent('sheet-open', {detail: remove}));
            }
        });
    }
    // 뒤로 가기로 돌아오면 선택 모드가 아닌 처음 모습으로 보여준다.
    window.addEventListener('pageshow', () => mode(false));
})();
