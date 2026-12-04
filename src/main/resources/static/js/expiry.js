// '만료일 지정'. 아래 창은 누른 줄의 값을 채워 연다. 상세의 창과 확인 필요 화면은 form이 바로 저장하고,
// 정리 화면의 창은 고른 값을 줄에 돌려준 뒤 'expiry-change'를 알린다.
(() => {
    // 날짜가 비면 '등록'을 막고, 지난 날짜면 알린다.
    function watch(form) {
        const date = form.querySelector('.expiry-date');
        const update = () => {
            form.querySelector('.expiry-register').disabled = !date.value;
            const today = new Intl.DateTimeFormat('en-CA', {timeZone: 'Asia/Seoul'}).format(new Date());
            form.querySelector('.expiry-past').hidden = !date.value || date.value >= today;
        };
        date.addEventListener('input', update);
        date.addEventListener('change', update);
        update();
        return {date, update};
    }

    const page = document.querySelector('.expiry-page');
    if (page) {
        watch(page);
    }

    const layer = document.getElementById('expiry-sheet');
    if (!layer) {
        return;
    }
    const form = layer.querySelector('form');
    const {date, update} = watch(form);
    let row = null;

    document.querySelectorAll('.expiry-row').forEach(button => button.addEventListener('click', () => {
        row = button;
        const data = row.dataset;
        const review = row.closest('.review-item');
        // 최종 확인과 사용자 모드는 지금 고른 폴더를 촬영일 앞에 붙인다.
        const folder = row.closest('.review-item, .item')?.querySelector('.review-category:checked, .category:checked');
        layer.querySelector('.expiry-name').textContent = folder
            ? `${folder.nextElementSibling.textContent} · ${data.name}` : data.name;
        const evidence = layer.querySelector('.expiry-evidence');
        evidence.hidden = !data.evidence;
        evidence.textContent = data.evidence ? `AI가 읽은 문장: “${data.evidence}”` : '';
        // 고른 날짜, 확인해 둔 날짜, AI가 읽은 날짜의 순서로 채운다. (ExpiryField.prefill)
        date.value = (data.choice === 'REGISTER' && data.date)
            || (data.saved === 'CONFIRMED' && data.savedDate) || data.aiDate || '';
        update();
    }));

    if (!form.hasAttribute('action')) {
        form.addEventListener('submit', event => {
            event.preventDefault();
            const choice = event.submitter ? event.submitter.value : 'REGISTER';
            row.dataset.choice = choice;
            row.dataset.date = choice === 'REGISTER' ? date.value : '';
            row.querySelector('.expiry-value').textContent = label(row.dataset);
            row.dispatchEvent(new CustomEvent('expiry-change', {bubbles: true}));
            layer.dispatchEvent(new Event('sheet-close'));
        });
    }

    // 서버의 ExpiryField.label과 같아야 한다.
    function label(data) {
        if (data.choice === 'REGISTER' && data.date) {
            return `${data.date} 등록`;
        }
        if (data.choice === 'NONE') {
            return '만료일 없음';
        }
        if (data.saved === 'CONFIRMED') {
            return `${data.savedDate} 등록`;
        }
        if (data.saved === 'NONE') {
            return '만료일 없음';
        }
        return data.choice === 'CHECK_LATER' ? '나중에 확인' : data.aiDate || '';
    }
})();
