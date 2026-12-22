// 탭 이동 모션. 탭을 누르면 페이지가 새로 열리므로, 누른 위치를 적어 두고 새 화면에서 이전 위치부터 옮겨 보여준다.
// 적어 둔 위치가 없거나(첫 방문, 새로고침, 뒤로 가기) 같은 탭이면 아무것도 하지 않는다. 값은 tokens.css에 있다.
(() => {
    const bar = document.currentScript.parentElement;
    const links = Array.from(bar.querySelectorAll('a'));
    const current = links.findIndex(link => link.getAttribute('aria-current') === 'page');
    const KEY = 'tabbar:move';

    links.forEach((link, index) => link.addEventListener('click', event => {
        if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || current < 0) {
            return;
        }
        try {
            sessionStorage.setItem(KEY, JSON.stringify({from: current, to: index}));
        } catch (error) {
            // 저장하지 못하면 모션 없이 이동한다.
        }
    }));

    let move = null;
    try {
        move = JSON.parse(sessionStorage.getItem(KEY));
        sessionStorage.removeItem(KEY);
    } catch (error) {
        return;
    }
    if (!move || move.to !== current || move.from === move.to || !links[move.from] || !bar.animate
            || matchMedia('(prefers-reduced-motion: reduce)').matches) {
        return;
    }

    const style = getComputedStyle(bar);
    const text = name => style.getPropertyValue(name).trim();
    const number = name => parseFloat(text(name));
    const bezier = text('--tabbar-motion-ease').match(/^cubic-bezier\((.+)\)$/);
    if (!bezier) {
        return;
    }
    const [x1, y1, x2, y2] = bezier[1].split(',').map(Number);
    const axis = (a, b, t) => 3 * a * t * (1 - t) * (1 - t) + 3 * b * t * t * (1 - t) + t * t * t;
    const ease = x => {
        let low = 0;
        let high = 1;
        for (let i = 0; i < 20; i++) {
            const middle = (low + high) / 2;
            if (axis(x1, x2, middle) < x) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return axis(y1, y2, low);
    };
    const clamp = value => Math.min(1, Math.max(0, value));
    const out = value => 1 - (1 - clamp(value)) ** 3;

    const press = number('--tabbar-motion-press');
    const delay = number('--tabbar-motion-travel-delay');
    const travel = number('--tabbar-motion-travel');
    const settleAt = number('--tabbar-motion-settle-at');
    const settle = number('--tabbar-motion-settle');
    const duration = Math.max(press, delay + travel, settleAt + settle);
    const pressScale = number('--tabbar-press-scale');
    const lensScale = number('--tabbar-lens-scale');
    const zoom = number('--tabbar-lens-zoom');
    const overshoot = number('--tabbar-lens-overshoot');

    const target = links[current];
    const distance = links[move.from].offsetLeft - target.offsetLeft;
    const element = (tag, className, parent) => {
        const created = document.createElement(tag);
        created.className = className;
        parent.append(created);
        return created;
    };
    const place = (node, left, top, width, height) => Object.assign(node.style,
            {left: `${left}px`, top: `${top}px`, width: `${width}px`, height: `${height}px`});

    // 렌즈는 목적지 자리에 두고 transform으로만 옮긴다.
    const lens = element('div', 'tabbar-lens', bar);
    lens.setAttribute('aria-hidden', 'true');
    place(lens, target.offsetLeft, target.offsetTop, target.offsetWidth, target.offsetHeight);
    const tint = element('div', 'tabbar-lens-tint', lens);
    const mirror = element('div', 'tabbar-mirror', lens);
    // 렌즈의 테두리 안쪽에서 원래 탭 행과 겹치게 놓는다.
    const left = target.offsetLeft + lens.clientLeft;
    const top = target.offsetTop + lens.clientTop;
    place(mirror, -left, -top, bar.clientWidth, bar.clientHeight);
    mirror.style.transformOrigin =
            `${target.offsetLeft + target.offsetWidth / 2}px ${target.offsetTop + target.offsetHeight / 2}px`;
    links.forEach(link => {
        const copy = element('span', 'tabbar-copy', mirror);
        copy.innerHTML = link.innerHTML;
        place(copy, link.offsetLeft, link.offsetTop, link.offsetWidth, link.offsetHeight);
    });

    const frames = {bar: [], lens: [], mirror: [], tint: []};
    const count = Math.ceil(duration / 16);
    for (let i = 0; i <= count; i++) {
        const time = duration * i / count;
        const offset = i / count;
        // 눌림(0→1) 뒤 정착(1→0)
        const lifted = out(time / press) * (1 - out((time - settleAt) / settle));
        const scale = 1 + (lensScale - 1) * lifted;
        const progress = clamp((time - delay) / travel);
        const eased = progress === 0 || progress === 1 ? progress : ease(progress);
        let x = distance * (1 - eased);
        if (eased > 1) {
            x = -Math.sign(distance) * Math.min(Math.abs(x), overshoot);
        }
        const magnify = (1 + (zoom - 1) * lifted) / scale;
        frames.bar.push({offset, transform: `scale(${1 + (pressScale - 1) * lifted})`});
        frames.lens.push({offset, transform: `translateX(${x}px) scale(${scale})`,
            opacity: 1 - clamp((time - settleAt) / settle)});
        frames.mirror.push({offset, transform: `translate(${-x * magnify}px) scale(${magnify})`});
        frames.tint.push({offset, opacity: 1 - out(time / press)});
    }

    bar.classList.add('moving');
    bar.animate(frames.bar, {duration});
    mirror.animate(frames.mirror, {duration, fill: 'forwards'});
    tint.animate(frames.tint, {duration, fill: 'forwards'});
    lens.animate(frames.lens, {duration, fill: 'forwards'}).onfinish = () => lens.remove();
    // 렌즈가 옅어지기 시작할 때 목적지의 색과 캡슐을 켠다.
    setTimeout(() => bar.classList.remove('moving'), settleAt);
})();
