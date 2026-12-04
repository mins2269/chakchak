// 스크롤에 따라 나타나는 효과를 CSS의 view() 타임라인이 없는 브라우저에서도 보여준다.
// 아직 화면 아래에 있는 것만 숨겼다가 들어오면 나타낸다. 이 파일이 실행되지 않으면 효과 없이 그대로 보인다.
(() => {
    if (!('IntersectionObserver' in window) || CSS.supports('animation-timeline: view()')
            || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
        return;
    }
    const observer = new IntersectionObserver(entries => entries.forEach(entry => {
        if (entry.isIntersecting) {
            entry.target.classList.replace('reveal-wait', 'reveal-in');
            observer.unobserve(entry.target);
        }
    }), {threshold: 0.15});
    document.querySelectorAll('.up, .inl, .inr, .pop').forEach(element => {
        if (element.getBoundingClientRect().top >= window.innerHeight) {
            element.classList.add('reveal-wait');
            observer.observe(element);
        }
    });
})();
