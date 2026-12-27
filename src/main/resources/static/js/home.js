// 홈: 아래에서 올리는 패널, 처음 한 번의 안내, 정리할 사진이 없을 때의 알림.
(() => {
    const open = document.getElementById('drawer-open');
    const close = document.getElementById('drawer-close');
    const drawer = document.getElementById('drawer');
    const dim = document.getElementById('drawer-dim');
    const behind = () => [document.querySelector('main'), open];

    function show(on) {
        drawer.hidden = dim.hidden = !on;
        document.body.classList.toggle('drawer-open', on);
        open.setAttribute('aria-expanded', String(on));
        behind().forEach(element => element.inert = on);
        (on ? close : open).focus({preventScroll: true});
    }

    // 손잡이를 끌면 따라 열고 닫는다. 누르기만 해도 된다.
    function drag(handle, direction, action) {
        let from = null;
        handle.addEventListener('pointerdown', event => from = event.clientY);
        handle.addEventListener('pointerup', event => {
            if (from !== null && (event.clientY - from) * direction > 30) {
                action();
            }
            from = null;
        });
        handle.addEventListener('click', action);
    }

    drag(open, -1, () => drawer.hidden && show(true));
    drag(close, 1, () => !drawer.hidden && show(false));
    dim.addEventListener('click', () => show(false));
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape' && !drawer.hidden) {
            show(false);
        }
    });

    const coach = document.getElementById('coach');
    const SEEN = 'perky-coach';
    // 사용 안내에서 끌어올리기를 이미 설명하므로, 안내를 본 기기에는 말풍선을 띄우지 않는다.
    if (document.querySelector('.guide')) {
        try {
            localStorage.setItem(SEEN, '1');
        } catch (error) {
            // 저장할 수 없으면 아래에서도 보여주지 않는다.
        }
    }
    if (coach) {
        let seen = true;
        try {
            seen = localStorage.getItem(SEEN) === '1';
        } catch (error) {
            // 저장할 수 없으면 매번 뜨지 않도록 보여주지 않는다.
        }
        coach.hidden = seen;
        coach.querySelector('button').addEventListener('click', () => {
            coach.hidden = true;
            try {
                localStorage.setItem(SEEN, '1');
            } catch (error) {
                // 위와 같다.
            }
        });
    }

    const perky = document.getElementById('perky');
    const empty = document.getElementById('empty-toast');
    let timer = null;
    perky.addEventListener('click', () => {
        if (!perky.dataset.sheetOpen) {
            clearTimeout(timer);
            empty.hidden = false;
            timer = setTimeout(() => empty.hidden = true, 2200);
        }
    });

    window.addEventListener('pageshow', event => {
        if (event.persisted && !drawer.hidden) {
            show(false);
        }
    });
})();
