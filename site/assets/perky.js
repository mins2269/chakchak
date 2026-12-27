// 퍼키 소개의 6장 넘기기: 손가락으로 밀기, 화살표, 점, 방향키
(() => {
    const rail = document.querySelector('.rail');
    const dots = [...document.querySelectorAll('.dot')];
    let current = 0;

    function mark() {
        dots.forEach((dot, index) => {
            dot.classList.toggle('on', index === current);
            dot.setAttribute('aria-current', String(index === current));
        });
    }

    function go(index) {
        current = Math.max(0, Math.min(dots.length - 1, index));
        rail.scrollTo({left: current * rail.clientWidth, behavior: 'smooth'});
        mark();
    }

    // scrollend를 모르는 Safari가 있어, 스크롤이 잠깐 멈추면 지금 장을 다시 센다.
    let timer = null;
    rail.addEventListener('scroll', () => {
        clearTimeout(timer);
        timer = setTimeout(() => {
            current = Math.round(rail.scrollLeft / rail.clientWidth);
            mark();
        }, 120);
    }, {passive: true});

    dots.forEach((dot, index) => dot.addEventListener('click', () => go(index)));
    document.querySelectorAll('.arr').forEach(
        arrow => arrow.addEventListener('click', () => go(current + Number(arrow.dataset.step))));
    document.addEventListener('keydown', event => {
        if (event.key === 'ArrowRight') {
            go(current + 1);
        }
        if (event.key === 'ArrowLeft') {
            go(current - 1);
        }
    });
    mark();
})();
