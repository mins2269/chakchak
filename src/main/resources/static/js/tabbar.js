// 탭 이동 모션: 선택 캡슐이 새 탭으로 미끄러지고 글자 색이 함께 바뀐다.
// 누르면 이 화면에서 바로 시작하고, 새 화면은 시작 시각부터 흐른 만큼 건너뛴 지점에서 이어 간다.
// 새로고침, 뒤로 가기, 같은 탭, 동작 줄이기에서는 움직이지 않는다. 값은 tokens.css에 있다.
(() => {
    const bar = document.currentScript.parentElement;
    const links = Array.from(bar.querySelectorAll('a'));
    const current = links.findIndex(link => link.getAttribute('aria-current') === 'page');
    const KEY = 'tabbar:move';
    if (current < 0 || !bar.animate) {
        return;
    }
    const reduced = matchMedia('(prefers-reduced-motion: reduce)');
    let running = [];
    let capsule = null;
    let leaving = false;

    const reset = () => {
        running.forEach(animation => animation.cancel());
        running = [];
        capsule?.remove();
        capsule = null;
        bar.classList.remove('moving');
    };

    // elapsed(ms)는 이미 흐른 시간이다.
    const slide = (from, to, elapsed) => {
        reset();
        const style = getComputedStyle(bar);
        const value = name => style.getPropertyValue(name).trim();
        const options = {
            duration: parseFloat(value('--tabbar-motion-duration')),
            easing: value('--tabbar-motion-ease'),
            fill: 'both'
        };
        if (elapsed >= options.duration) {
            return;
        }
        const idle = {color: value('--tabbar-text'), fontWeight: 500};
        const selected = {color: getComputedStyle(links[current]).color, fontWeight: 700};
        // 이 화면에서 선택색을 읽은 뒤에 표시를 지운다.
        bar.classList.add('moving');

        const target = links[to];
        capsule = document.createElement('span');
        capsule.className = 'tabbar-capsule';
        capsule.setAttribute('aria-hidden', 'true');
        Object.assign(capsule.style, {
            left: `${target.offsetLeft}px`, top: `${target.offsetTop}px`,
            width: `${target.offsetWidth}px`, height: `${target.offsetHeight}px`
        });
        bar.append(capsule);

        const distance = links[from].offsetLeft - target.offsetLeft;
        running = [
            capsule.animate([{transform: `translateX(${distance}px)`}, {transform: 'translateX(0)'}], options),
            links[from].animate([selected, idle], options),
            target.animate([idle, selected], options)
        ];
        running.forEach(animation => animation.currentTime = elapsed);
    };

    links.forEach((link, index) => link.addEventListener('click', event => {
        if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey) {
            return;
        }
        leaving = true;
        if (index === current || reduced.matches) {
            return;
        }
        try {
            sessionStorage.setItem(KEY, JSON.stringify({from: current, to: index, start: Date.now()}));
        } catch (error) {
            // 저장하지 못하면 새 화면에서는 이어 가지 않는다.
        }
        slide(current, index, 0);
    }));
    // 탭바로 이동할 때와 첫 방문 안내가 있는 화면을 떠날 때는 화면 페이드를 건너뛴다.
    // 다른 이동은 motion.css의 전환을 그대로 쓴다. 아이폰은 페이드하는 동안 상단을 흰색으로 칠해,
    // 어두운 안내 화면끼리 넘어갈 때 상단이 번쩍인다.
    addEventListener('pageswap', event => {
        if (leaving || document.querySelector('.guide')) {
            event.viewTransition?.skipTransition();
        }
    });
    // 뒤로 가기로 되살아난 화면은 처음 모습이어야 한다.
    addEventListener('pageshow', event => {
        if (event.persisted) {
            leaving = false;
            reset();
        }
    });

    // 새 화면: 이전 화면에서 시작한 이동을 이어 간다.
    let move = null;
    try {
        move = JSON.parse(sessionStorage.getItem(KEY));
        sessionStorage.removeItem(KEY);
    } catch (error) {
        return;
    }
    if (move && move.to === current && links[move.from] && !reduced.matches
            && performance.getEntriesByType('navigation')[0]?.type === 'navigate') {
        slide(move.from, move.to, Math.max(0, Date.now() - move.start));
        running[0]?.finished.then(reset, () => {});
    }
})();
