// 홈: 아래에서 올리는 패널, 처음 한 번의 안내, 정리할 사진이 없을 때의 알림.
(() => {
    const open = document.getElementById('drawer-open');
    const close = document.getElementById('drawer-close');
    const drawer = document.getElementById('drawer');
    const dim = document.getElementById('drawer-dim');
    const body = drawer.querySelector('.drawer-body');
    const behind = () => [document.querySelector('main'), open];
    const still = window.matchMedia('(prefers-reduced-motion: reduce)');
    // 닫힌 패널이 바닥선(탭바 윗선) 아래로 완전히 내려가는 거리
    const distance = () => drawer.offsetHeight;

    // keyboard: 키보드로 연 경우에만 버튼에 포커스를 둔다. 손으로 연 때에 두면 포커스 테두리가 선으로 남는다.
    function show(on, keyboard) {
        drawer.hidden = dim.hidden = !on;
        drawer.style.transform = drawer.style.clipPath = dim.style.opacity = '';
        document.body.classList.remove('drawer-dragging');
        document.body.classList.toggle('drawer-open', on);
        open.setAttribute('aria-expanded', String(on));
        behind().forEach(element => element.inert = on);
        if (keyboard) {
            (on ? close : open).focus({preventScroll: true});
        } else if (on) {
            drawer.focus({preventScroll: true});
        }
    }

    // 패널을 offset만큼 내린 곳에 둔다. 0이면 다 열린 모습이다. 바닥선 아래로 내려간 만큼은 잘라 낸다.
    // 잘라 내는 값은 위의 그림자가 남도록 위쪽을 넉넉히 둔다.
    function place(offset) {
        drawer.style.transform = `translateY(${offset}px)`;
        drawer.style.clipPath = `inset(-60px 0 ${offset}px 0 round 32px)`;
        dim.style.opacity = String(1 - offset / distance());
    }

    // 놓은 자리에서 끝까지 미끄러진 뒤 상태를 바꾼다.
    let settling = false;
    function settle(on) {
        if (still.matches) {
            show(on);
            return;
        }
        settling = true;
        drawer.style.transition = 'transform .22s ease-out, clip-path .22s ease-out';
        dim.style.transition = 'opacity .22s ease-out';
        place(on ? 0 : distance());
        setTimeout(() => {
            drawer.style.transition = dim.style.transition = '';
            settling = false;
            show(on);
        }, 230);
    }

    // 손가락을 따라 움직이고, 놓을 때의 거리와 속도로 정한다. opening은 닫힌 상태에서 끌어 올리는 경우다.
    let gesture = null;
    function start(y, time, opening) {
        gesture = settling ? null : {from: y, y, time, speed: 0, opening, moved: false};
    }

    function move(y, time) {
        if (!gesture) {
            return false;
        }
        const travelled = y - gesture.from;
        if (!gesture.moved) {
            if ((gesture.opening ? -travelled : travelled) < 6) {
                return false;
            }
            gesture.moved = true;
            drawer.hidden = dim.hidden = false;
            document.body.classList.add('drawer-dragging');
        }
        gesture.speed = (y - gesture.y) / Math.max(1, time - gesture.time);
        gesture.y = y;
        gesture.time = time;
        place(Math.min(distance(), Math.max(0, (gesture.opening ? distance() : 0) + travelled)));
        return true;
    }

    function end(time) {
        const done = gesture;
        gesture = null;
        if (!done || !done.moved) {
            return false;
        }
        const towards = done.opening ? -1 : 1;
        const travelled = (done.y - done.from) * towards;
        // 멈췄다가 놓으면 속도는 보지 않는다.
        const speed = time - done.time > 100 ? 0 : done.speed * towards;
        const passed = speed > .4 || (speed > -.4 && travelled > distance() * .25);
        settle(done.opening ? passed : !passed);
        return true;
    }

    // 손잡이: 끌거나 누른다.
    function handle(button, opening) {
        let dragged = false;
        button.addEventListener('pointerdown', event => {
            dragged = false;
            button.setPointerCapture(event.pointerId);
            start(event.clientY, event.timeStamp, opening);
        });
        button.addEventListener('pointermove', event => move(event.clientY, event.timeStamp));
        button.addEventListener('pointerup', event => dragged = end(event.timeStamp));
        button.addEventListener('pointercancel', event => dragged = end(event.timeStamp));
        button.addEventListener('click', event => {
            // 끌고 난 뒤의 click은 버린다. detail이 0이면 키보드로 누른 것이다.
            if (!dragged && !settling) {
                show(opening, event.detail === 0);
            }
            dragged = false;
        });
    }

    handle(open, true);
    handle(close, false);

    // 목록: 맨 위에서 아래로 끌 때만 패널이 따라 내려가고, 그 밖에는 목록을 스크롤한다.
    body.addEventListener('touchstart', event => {
        gesture = null;
        if (event.touches.length === 1 && body.scrollTop <= 0) {
            start(event.touches[0].clientY, event.timeStamp, false);
        }
    }, {passive: true});
    body.addEventListener('touchmove', event => {
        const y = event.touches[0].clientY;
        if (gesture && !gesture.moved && y < gesture.from) {
            gesture = null;
        }
        if (move(y, event.timeStamp) && event.cancelable) {
            event.preventDefault();
        }
    }, {passive: false});
    body.addEventListener('touchend', event => end(event.timeStamp));
    body.addEventListener('touchcancel', event => end(event.timeStamp));

    dim.addEventListener('click', () => show(false));
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape' && !drawer.hidden) {
            show(false, true);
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
