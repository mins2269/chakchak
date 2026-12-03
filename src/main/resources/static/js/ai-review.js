// 접힌 카드의 요약을 고친 값에 맞춘다. 없어도 입력과 적용은 그대로 동작한다.
(() => {
    document.querySelectorAll('.review-item').forEach(item => {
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
        });
    });
})();
