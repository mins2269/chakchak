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
        if (on) {
            closeCoach();
        }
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
    const SLOP = 10;      // 이보다 적게 움직이면 누른 것으로 본다.
    const DISTANCE = 40;  // 이만큼 끌면 열리거나 닫힌다.
    const FLICK = .4;     // px/ms. 이보다 빠르게 튕기면 짧게 끌어도 열리거나 닫힌다.
    let gesture = null;

    function start(y, time, opening) {
        gesture = settling ? null : {from: y, opening, moved: false, trail: [{y, time}]};
    }

    function move(y, time) {
        if (!gesture) {
            return false;
        }
        const travelled = y - gesture.from;
        if (!gesture.moved) {
            if ((gesture.opening ? -travelled : travelled) < SLOP) {
                return false;
            }
            gesture.moved = true;
            drawer.hidden = dim.hidden = false;
            document.body.classList.add('drawer-dragging');
        }
        // 속도는 마지막 0.1초의 움직임으로 잰다. 한 번의 값은 들쭉날쭉하다.
        gesture.trail.push({y, time});
        while (gesture.trail.length > 2 && time - gesture.trail[0].time > 100) {
            gesture.trail.shift();
        }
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
        const first = done.trail[0];
        const last = done.trail[done.trail.length - 1];
        const travelled = (last.y - done.from) * towards;
        // 멈췄다가 놓으면 속도는 보지 않는다.
        const speed = time - last.time > 100 ? 0 : (last.y - first.y) / Math.max(1, last.time - first.time) * towards;
        const passed = speed > FLICK || (speed > -FLICK && travelled >= DISTANCE);
        settle(done.opening ? passed : !passed);
        return true;
    }

    // element에서 시작한 끌기를 받는다. 손가락은 touch 이벤트로 받는다. 아이폰은 pointer 이벤트를
    // 스크롤에 넘기며 끊는(pointercancel) 일이 있다. 누르기(click)는 각 요소가 그대로 처리한다.
    function swipe(element, opening, allowed) {
        element.addEventListener('touchstart', event => {
            gesture = null;
            if (event.touches.length === 1 && allowed()) {
                start(event.touches[0].clientY, event.timeStamp, opening);
            }
        }, {passive: true});
        element.addEventListener('touchmove', event => {
            if (!gesture) {
                return;
            }
            const y = event.touches[0].clientY;
            const towards = (y - gesture.from) * (gesture.opening ? -1 : 1);
            if (towards < 0 && !gesture.moved) {
                gesture = null;
                return;
            }
            // 첫 움직임부터 막아야 아이폰이 화면을 튕기거나 스크롤하지 않는다.
            if (towards > 0 && event.cancelable) {
                event.preventDefault();
            }
            move(y, event.timeStamp);
        }, {passive: false});
        element.addEventListener('touchend', event => {
            // 끌고 난 뒤에는 click이 생기지 않게 한다.
            if (end(event.timeStamp) && event.cancelable) {
                event.preventDefault();
            }
        });
        element.addEventListener('touchcancel', event => end(event.timeStamp));

        element.addEventListener('pointerdown', event => {
            if (event.pointerType !== 'mouse' || event.button !== 0 || !allowed()) {
                return;
            }
            start(event.clientY, event.timeStamp, opening);
            const follow = moved => move(moved.clientY, moved.timeStamp);
            window.addEventListener('pointermove', follow);
            window.addEventListener('pointerup', released => {
                window.removeEventListener('pointermove', follow);
                if (end(released.timeStamp)) {
                    const swallow = click => {
                        click.preventDefault();
                        click.stopPropagation();
                    };
                    window.addEventListener('click', swallow, {capture: true, once: true});
                    setTimeout(() => window.removeEventListener('click', swallow, {capture: true}));
                }
            }, {once: true});
        });
        element.addEventListener('dragstart', event => event.preventDefault());
    }

    // 여는 끌기: 손잡이, 손잡이가 있는 탭바 전체, 처음 안내의 어두운 바탕
    const closed = () => drawer.hidden && !document.querySelector('.guide');
    [open, document.querySelector('.tabbar'), document.querySelector('#coach button')]
        .filter(Boolean).forEach(element => swipe(element, true, closed));
    // 닫는 끌기: 패널의 손잡이, 그리고 목록이 맨 위일 때의 목록
    swipe(close, false, () => true);
    swipe(body, false, () => body.scrollTop <= 0);

    // detail이 0이면 키보드로 누른 것이다.
    open.addEventListener('click', event => !settling && show(true, event.detail === 0));
    close.addEventListener('click', event => !settling && show(false, event.detail === 0));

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
        coach.querySelector('button').addEventListener('click', closeCoach);
    }

    function closeCoach() {
        const bubble = document.getElementById('coach');
        if (!bubble || bubble.hidden) {
            return;
        }
        bubble.hidden = true;
        try {
            localStorage.setItem('perky-coach', '1');
        } catch (error) {
            // 저장할 수 없으면 다음에 다시 보일 수 있다.
        }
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
