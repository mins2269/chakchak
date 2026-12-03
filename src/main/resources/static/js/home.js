// 대표 사진을 불러오지 못한 폴더 카드는 색 카드로 되돌린다.
document.querySelectorAll('.card-cover').forEach(image => {
    const fallback = () => {
        image.closest('.folder-card').classList.remove('has-cover');
        image.remove();
    };
    // 스크립트보다 먼저 실패했을 수 있다.
    if (image.complete && image.naturalWidth === 0) {
        fallback();
    } else {
        image.addEventListener('error', fallback);
    }
});
