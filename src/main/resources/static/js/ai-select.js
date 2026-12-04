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
    // 오늘의 1인당 한도. 기존 제안이 있는 사진 등은 한도를 쓰지 않는다.
    const remaining = Number(form.dataset.remaining);
    const counted = (box) => box.dataset.counted === 'true';
    const countedChecked = () => boxes().filter((box) => box.checked && counted(box)).length;
    // 남은 장수가 없으면 화면에 이미 안내가 있어 되풀이하지 않는다.
    const limitNotice = () => remaining === 0 ? '' : '오늘은 ' + remaining + '장까지 새로 분석할 수 있어요.';

    function update() {
        counter.textContent = String(checkedCount());
    }

    form.addEventListener('change', (event) => {
        if (event.target.name === 'item' && event.target.checked && checkedCount() > max) {
            event.target.checked = false;
            notice.textContent = '한 번에 최대 ' + max + '장까지 선택할 수 있어요.';
        } else if (event.target.name === 'item' && event.target.checked && countedChecked() > remaining) {
            event.target.checked = false;
            notice.textContent = limitNotice();
        } else {
            notice.textContent = '';
        }
        update();
    });

    selectAll.hidden = false;
    clearAll.hidden = false;
    selectAll.addEventListener('click', () => {
        const available = boxes();
        let total = 0;
        let used = 0;
        let limited = false;
        available.forEach((box) => {
            const overQuota = counted(box) && used >= remaining;
            box.checked = total < max && !overQuota;
            limited = limited || (total < max && overQuota);
            if (box.checked) {
                total += 1;
                used += counted(box) ? 1 : 0;
            }
        });
        if (limited) {
            notice.textContent = limitNotice();
        } else {
            notice.textContent = available.length > max ? '오래된 것부터 ' + max + '장을 선택했어요.' : '';
        }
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
