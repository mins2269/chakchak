// 접힌 카드의 요약을 고친 값에 맞추고, 만료일 선택을 함께 보낼 값에 옮긴다.
(() => {
    document.querySelectorAll('.review-item').forEach(item => {
        const row = item.querySelector('.expiry-row');
        item.addEventListener('expiry-change', () => {
            item.querySelector('.expiry-choice-input').value = row.dataset.choice;
            item.querySelector('.expiry-date-input').value = row.dataset.date;
        });
        item.addEventListener('input', () => {
            const title = item.querySelector('.review-title').value.trim();
            const tags = item.querySelector('.review-tags').value.trim();
            const category = item.querySelector('.review-category:checked');
            const heading = item.querySelector('.head-title');
            heading.textContent = title || heading.dataset.empty;
            item.querySelector('.head-category').textContent =
                    category ? category.nextElementSibling.textContent : '해당 없음';
            item.querySelector('.head-tags').textContent =
                    tags.split(',').map(tag => tag.trim()).filter(Boolean).join(' · ') || '없음';
            // 만료일 줄은 알림이 켜진 폴더를 골랐을 때만 보인다.
            const alert = category !== null && category.dataset.alert === 'true';
            row.hidden = !alert;
            const meta = item.querySelector('.expiry-meta');
            if (meta) {
                meta.hidden = alert;
            }
        });
    });
})();
