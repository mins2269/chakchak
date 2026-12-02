// 전체 선택과 선택 장수 표시. 서버도 같은 제한을 확인한다.
(function () {
    const form = document.getElementById('ai-select');
    if (!form) {
        return;
    }
    const max = Number(form.dataset.max);
    const counter = document.getElementById('selected-count');
    const notice = document.getElementById('select-notice');
    const selectAll = document.getElementById('select-all');
    const clearAll = document.getElementById('clear-all');
    const boxes = () => Array.from(form.querySelectorAll('input[name="item"]:not(:disabled)'));
    const checkedCount = () => boxes().filter((box) => box.checked).length;

    function update() {
        counter.textContent = String(checkedCount());
    }

    form.addEventListener('change', (event) => {
        if (event.target.name === 'item' && event.target.checked && checkedCount() > max) {
            event.target.checked = false;
            notice.textContent = '한 번에 최대 ' + max + '장까지 선택할 수 있어요.';
        } else {
            notice.textContent = '';
        }
        update();
    });

    selectAll.hidden = false;
    clearAll.hidden = false;
    selectAll.addEventListener('click', () => {
        const available = boxes();
        available.forEach((box, index) => {
            box.checked = index < max;
        });
        notice.textContent = available.length > max
                ? '오래된 것부터 ' + max + '장을 선택했어요.' : '';
        update();
    });
    clearAll.addEventListener('click', () => {
        boxes().forEach((box) => {
            box.checked = false;
        });
        notice.textContent = '';
        update();
    });
    update();
})();
