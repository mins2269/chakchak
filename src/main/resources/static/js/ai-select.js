// 고른 장수를 버튼에 보여주고, 한 번의 장수와 오늘 남은 장수를 넘지 않게 한다. 서버도 같은 제한을 확인한다.
(() => {
    const form = document.getElementById('ai-select');
    if (!form) {
        return;
    }
    const max = Number(form.dataset.max);
    // 기존 제안이 있는 사진 등은 오늘의 한도를 쓰지 않는다.
    const remaining = Number(form.dataset.remaining);
    const notice = document.getElementById('select-notice');
    const go = document.getElementById('ai-go');
    const manual = document.getElementById('ai-manual');
    const pickPage = manual.getAttribute('href');
    const boxes = Array.from(form.querySelectorAll('input[name="item"]:not(:disabled)'));
    const chosen = () => boxes.filter(box => box.checked);

    function update() {
        const picked = chosen();
        go.textContent = picked.length ? `선택한 ${picked.length}장 AI 분석` : '사진을 선택해 주세요';
        go.disabled = picked.length === 0;
        manual.href = picked.length ? '/organize?' + picked.map(box => 'pick=' + box.value).join('&') : pickPage;
    }

    form.addEventListener('change', event => {
        const box = event.target;
        notice.textContent = '';
        if (box.checked && chosen().length > max) {
            box.checked = false;
            emphasize(notice, `한 번에 최대 ${max}장까지 선택할 수 있어요.`, `${max}장`);
        } else if (box.checked && chosen().filter(b => b.dataset.counted === 'true').length > remaining) {
            box.checked = false;
            emphasize(notice, `오늘은 ${remaining}장까지 새로 분석할 수 있어요.`, `${remaining}장`);
        }
        update();
    });

    window.addEventListener('pageshow', update);
    update();
})();
