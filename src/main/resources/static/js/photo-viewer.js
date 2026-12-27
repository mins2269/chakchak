// 사진 정보의 사진을 누르면 원본을 전체 화면으로 연다.
// 두 손가락 확대·이동, 두 번 눌러 확대, 닫기 버튼, 아래로 쓸어 닫기. 뒤로 가기는 뷰어만 닫는다.
// 원본은 열 때만 받고, 그동안은 화면에 있던 작은 사진을 보여준다.
(() => {
    const opener = document.getElementById('photo-open');
    const viewer = document.getElementById('viewer');
    const stage = document.getElementById('viewer-stage');
    const image = document.getElementById('viewer-image');
    const status = document.getElementById('viewer-status');
    const closeButton = document.getElementById('viewer-close');
    const themeColor = document.querySelector('meta[name="theme-color"]');
    const originalColor = themeColor.content;
    const MAX_SCALE = 5;
    const DOUBLE_TAP_SCALE = 2.5;

    let scale = 1;
    let x = 0;
    let y = 0;
    let loaded = false;
    let closing = false;
    const pointers = new Map();
    let start = null;
    let pinch = null;
    let multi = false;
    let lastTap = null;

    const draw = () => {
        image.style.transform = `translate(${x}px, ${y}px) scale(${scale})`;
        viewer.style.setProperty('--dim', scale === 1 ? Math.max(0.3, 1 - Math.max(0, y) / 400) : 1);
    };

    // 확대·이동의 기준점: 여백을 뺀 사진 영역의 가운데
    const center = () => ({
        x: image.offsetLeft + image.offsetWidth / 2,
        y: image.offsetTop + image.offsetHeight / 2
    });

    // 화면보다 커진 방향은 사진의 가장자리가 화면 안쪽으로 들어오지 않게 하고, 아니면 가운데에 둔다.
    const within = (offset, size, mid, screen) => size <= screen
        ? 0
        : Math.min(size / 2 - mid, Math.max(screen - size / 2 - mid, offset));

    const clamp = () => {
        const ratio = image.naturalWidth / image.naturalHeight || 1;
        const fitWidth = Math.min(image.offsetWidth, image.offsetHeight * ratio);
        const mid = center();
        x = within(x, fitWidth * scale, mid.x, stage.clientWidth);
        y = within(y, fitWidth / ratio * scale, mid.y, stage.clientHeight);
    };

    // 화면의 (px, py)에 있던 곳이 그대로 있게 배율을 바꾼다.
    const zoomTo = (next, px, py) => {
        const mid = center();
        x = px - mid.x - (px - mid.x - x) * next / scale;
        y = py - mid.y - (py - mid.y - y) * next / scale;
        scale = next;
    };

    const reset = () => {
        scale = 1;
        x = 0;
        y = 0;
        pointers.clear();
        start = null;
        pinch = null;
        lastTap = null;
        draw();
    };

    const loadOriginal = () => {
        if (loaded) {
            return;
        }
        status.textContent = '원본을 불러오는 중…';
        const full = new Image();
        full.onload = () => {
            loaded = true;
            image.src = full.src;
            status.textContent = '';
        };
        full.onerror = () => status.textContent = '원본을 불러오지 못했어요.';
        full.src = opener.href;
    };

    const show = () => {
        closing = false;
        if (!image.getAttribute('src')) {
            image.src = opener.querySelector('img').currentSrc;
        }
        viewer.hidden = false;
        reset();
        themeColor.content = '#000000';
        document.documentElement.classList.add('viewer-open');
        // 버튼에 초점 테두리가 뜨지 않게 뷰어 자체에 둔다. Tab을 누르면 닫기 버튼으로 간다.
        viewer.focus({preventScroll: true});
        loadOriginal();
    };

    const hide = () => {
        if (viewer.hidden) {
            return;
        }
        viewer.hidden = true;
        themeColor.content = originalColor;
        document.documentElement.classList.remove('viewer-open');
        opener.focus({preventScroll: true});
    };

    // 열 때 방문 기록을 하나 쌓았으므로, 닫기도 뒤로 가기로 한다.
    const close = () => {
        if (!closing) {
            closing = true;
            history.back();
        }
    };

    opener.addEventListener('click', event => {
        event.preventDefault();
        history.pushState({viewer: true}, '');
        show();
    });
    addEventListener('popstate', event => event.state?.viewer ? show() : hide());
    closeButton.addEventListener('click', close);
    addEventListener('keydown', event => {
        if (event.key === 'Escape' && !viewer.hidden) {
            close();
        }
    });
    // 뷰어를 연 채 새로고침한 기록은 지운다.
    if (history.state?.viewer) {
        history.replaceState(null, '');
    }

    const point = event => ({x: event.clientX, y: event.clientY});
    const middle = () => {
        const [a, b] = [...pointers.values()];
        return {x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, distance: Math.hypot(a.x - b.x, a.y - b.y)};
    };
    const begin = (position, time) => start = {...position, time, tx: x, ty: y, moved: false};

    stage.addEventListener('pointerdown', event => {
        try {
            stage.setPointerCapture(event.pointerId);
        } catch (error) {
            // 잡지 못해도 이 영역 안의 움직임은 받는다.
        }
        image.classList.remove('smooth');
        pointers.set(event.pointerId, point(event));
        if (pointers.size === 1) {
            multi = false;
            begin(point(event), event.timeStamp);
        } else if (pointers.size === 2) {
            multi = true;
            if (scale === 1) {
                y = 0;
            }
            pinch = {...middle(), scale, tx: x, ty: y};
        }
    });

    stage.addEventListener('pointermove', event => {
        if (!pointers.has(event.pointerId)) {
            return;
        }
        pointers.set(event.pointerId, point(event));
        if (pointers.size >= 2 && pinch) {
            const now = middle();
            const next = Math.min(MAX_SCALE, Math.max(1, pinch.scale * now.distance / pinch.distance));
            const mid = center();
            x = now.x - mid.x - (pinch.x - mid.x - pinch.tx) * next / pinch.scale;
            y = now.y - mid.y - (pinch.y - mid.y - pinch.ty) * next / pinch.scale;
            scale = next;
            clamp();
        } else if (start) {
            const dx = event.clientX - start.x;
            const dy = event.clientY - start.y;
            start.moved = start.moved || Math.hypot(dx, dy) > 10;
            if (scale > 1) {
                x = start.tx + dx;
                y = start.ty + dy;
                clamp();
            } else if (!multi) {
                y = Math.max(0, dy);
            }
        }
        draw();
    });

    const release = (event, cancelled) => {
        if (!pointers.delete(event.pointerId)) {
            return;
        }
        if (pointers.size === 1) {
            // 한 손가락만 남으면 거기서부터 다시 끌어, 사진이 튀지 않게 한다.
            pinch = null;
            begin([...pointers.values()][0], event.timeStamp);
            return;
        }
        if (pointers.size > 0 || !start) {
            return;
        }
        const elapsed = event.timeStamp - start.time;
        const tapped = !cancelled && !multi && !start.moved && elapsed < 300;
        const swiped = !cancelled && !multi && scale === 1 && (y > 100 || (y > 40 && y / elapsed > 0.5));
        start = null;
        pinch = null;
        if (swiped) {
            close();
            return;
        }
        image.classList.add('smooth');
        if (tapped && lastTap && event.timeStamp - lastTap.time < 300
                && Math.hypot(event.clientX - lastTap.x, event.clientY - lastTap.y) < 40) {
            lastTap = null;
            zoomTo(scale > 1 ? 1 : DOUBLE_TAP_SCALE, event.clientX, event.clientY);
        } else {
            lastTap = tapped ? {...point(event), time: event.timeStamp} : null;
        }
        clamp();
        draw();
    };
    stage.addEventListener('pointerup', event => release(event, false));
    stage.addEventListener('pointercancel', event => release(event, true));
    // iOS Safari가 화면 전체를 확대하지 않게 한다.
    ['gesturestart', 'gesturechange', 'dblclick'].forEach(
        name => viewer.addEventListener(name, event => event.preventDefault()));
    addEventListener('resize', () => {
        if (!viewer.hidden) {
            clamp();
            draw();
        }
    });
})();
