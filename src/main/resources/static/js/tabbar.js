// 탭 이동 모션. 탭을 누르면 페이지가 새로 열리므로 두 화면이 이어서 보여준다.
// 누르는 순간 이 화면에서 캡슐이 렌즈로 떠오르고, 새 화면이 다 나타난 뒤에 렌즈가 목적지로 옮겨 가 가라앉는다.
// 적어 둔 위치가 없거나(첫 방문, 새로고침, 뒤로 가기) 같은 탭이면 옮기지 않는다. 값은 tokens.css에 있다.
(() => {
    const bar = document.currentScript.parentElement;
    const links = Array.from(bar.querySelectorAll('a'));
    const current = links.findIndex(link => link.getAttribute('aria-current') === 'page');
    const KEY = 'tabbar:move';
    if (current < 0 || !bar.animate) {
        return;
    }
    const reduced = matchMedia('(prefers-reduced-motion: reduce)');

    const style = getComputedStyle(bar);
    const text = name => style.getPropertyValue(name).trim();
    const number = name => parseFloat(text(name));
    const clamp = value => Math.min(1, Math.max(0, value));
    const out = value => 1 - (1 - clamp(value)) ** 3;
    const element = (tag, className, parent) => {
        const created = document.createElement(tag);
        created.className = className;
        parent.append(created);
        return created;
    };
    const place = (node, left, top, width, height) => Object.assign(node.style,
            {left: `${left}px`, top: `${top}px`, width: `${width}px`, height: `${height}px`});

    // index번째 탭 자리에 렌즈를 만든다. 이후에는 transform과 opacity로만 움직인다.
    const build = index => {
        const at = links[index];
        const lens = element('div', 'tabbar-lens', bar);
        lens.setAttribute('aria-hidden', 'true');
        place(lens, at.offsetLeft, at.offsetTop, at.offsetWidth, at.offsetHeight);
        const tint = element('div', 'tabbar-lens-tint', lens);
        const mirror = element('div', 'tabbar-mirror', lens);
        // 렌즈의 테두리 안쪽에서 원래 탭 행과 겹치게 놓는다.
        place(mirror, -(at.offsetLeft + lens.clientLeft), -(at.offsetTop + lens.clientTop),
                bar.clientWidth, bar.clientHeight);
        mirror.style.transformOrigin = `${at.offsetLeft + at.offsetWidth / 2}px ${at.offsetTop + at.offsetHeight / 2}px`;
        links.forEach(link => {
            const copy = element('span', 'tabbar-copy', mirror);
            copy.innerHTML = link.innerHTML;
            place(copy, link.offsetLeft, link.offsetTop, link.offsetWidth, link.offsetHeight);
        });
        return {lens, tint, mirror};
    };

    // state(시각)은 {lifted: 떠오른 정도 0~1, x: 렌즈의 가로 위치, opacity, tint}를 돌려준다.
    const animate = (parts, duration, state) => {
        const pressScale = number('--tabbar-press-scale');
        const lensScale = number('--tabbar-lens-scale');
        const zoom = number('--tabbar-lens-zoom');
        const frames = {bar: [], lens: [], mirror: [], tint: []};
        const count = Math.ceil(duration / 16);
        for (let i = 0; i <= count; i++) {
            const offset = i / count;
            const {lifted, x, opacity, tint} = state(duration * offset);
            const scale = 1 + (lensScale - 1) * lifted;
            const magnify = (1 + (zoom - 1) * lifted) / scale;
            frames.bar.push({offset, transform: `scale(${1 + (pressScale - 1) * lifted})`});
            frames.lens.push({offset, transform: `translateX(${x}px) scale(${scale})`, opacity});
            frames.mirror.push({offset, transform: `translate(${-x * magnify}px) scale(${magnify})`});
            frames.tint.push({offset, opacity: tint});
        }
        const options = {duration, fill: 'both'};
        return [bar.animate(frames.bar, options), parts.lens.animate(frames.lens, options),
            parts.mirror.animate(frames.mirror, options), parts.tint.animate(frames.tint, options)];
    };

    // ---- 누르는 순간: 이 화면의 선택 캡슐이 렌즈로 떠오른다. ----
    let pressed = null;
    const release = () => {
        if (pressed) {
            pressed.animations.forEach(animation => animation.cancel());
            pressed.lens.remove();
            pressed = null;
        }
    };
    links.forEach((link, index) => {
        link.addEventListener('pointerdown', event => {
            if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey
                    || index === current || reduced.matches || bar.querySelector('.tabbar-lens')) {
                return;
            }
            const parts = build(current);
            const press = number('--tabbar-motion-press');
            pressed = {lens: parts.lens, link, animations: animate(parts, press, time => {
                const lifted = out(time / press);
                return {lifted, x: 0, opacity: 1, tint: 1 - lifted};
            })};
        });
        link.addEventListener('click', event => {
            if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey) {
                return;
            }
            try {
                sessionStorage.setItem(KEY, JSON.stringify({from: current, to: index}));
            } catch (error) {
                // 저장하지 못하면 모션 없이 이동한다.
            }
        });
    });
    // 누른 채 벗어나거나 스크롤·길게 누르기로 취소하면 되돌린다. 뒤로 가기로 돌아온 화면도 처음 모습이어야 한다.
    addEventListener('pointerup', event => {
        if (pressed && !pressed.link.contains(document.elementFromPoint(event.clientX, event.clientY))) {
            release();
        }
    });
    addEventListener('pointercancel', release);
    addEventListener('pageshow', event => {
        if (event.persisted) {
            release();
        }
    });

    // ---- 새 화면: 이전 탭에서 옮겨 온다. ----
    let move = null;
    try {
        move = JSON.parse(sessionStorage.getItem(KEY));
        sessionStorage.removeItem(KEY);
    } catch (error) {
        return;
    }
    if (!move || move.to !== current || move.from === move.to || !links[move.from] || reduced.matches) {
        return;
    }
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

    const travel = number('--tabbar-motion-travel');
    const settleAt = number('--tabbar-motion-settle-at');
    const settle = number('--tabbar-motion-settle');
    const overshoot = number('--tabbar-lens-overshoot');
    const distance = links[move.from].offsetLeft - links[current].offsetLeft;

    bar.classList.add('moving');
    const parts = build(current);
    const animations = animate(parts, Math.max(travel, settleAt + settle), time => {
        const progress = clamp(time / travel);
        const eased = progress === 0 || progress === 1 ? progress : ease(progress);
        let x = distance * (1 - eased);
        if (eased > 1) {
            x = -Math.sign(distance) * Math.min(Math.abs(x), overshoot);
        }
        const settled = clamp((time - settleAt) / settle);
        return {lifted: 1 - out(settled), x, opacity: 1 - settled, tint: 0};
    });
    // 첫 모습(이전 탭에 뜬 렌즈)에서 멈춰 둔다.
    animations.forEach(animation => animation.pause());

    let started = false;
    const start = () => {
        if (started) {
            return;
        }
        started = true;
        animations.forEach(animation => animation.play());
        animations[1].onfinish = () => {
            animations.forEach(animation => animation.cancel());
            parts.lens.remove();
        };
        // 렌즈가 옅어지기 시작할 때 목적지의 색과 캡슐을 켠다.
        animations[1].ready.then(() => setTimeout(() => bar.classList.remove('moving'), settleAt));
    };
    // 화면 전환(페이드) 중에는 탭바의 움직임이 화면에 그려지지 않는다. 처음 그린 뒤 전환이 끝나면 시작한다.
    requestAnimationFrame(() => requestAnimationFrame(() => {
        const transitions = document.getAnimations().filter(animation =>
                animation.effect && String(animation.effect.pseudoElement).startsWith('::view-transition'));
        Promise.allSettled(transitions.map(animation => animation.finished)).then(start);
    }));
    // 끝을 알 수 없는 경우에도 렌즈가 남지 않게 한다.
    setTimeout(start, 600);
})();
