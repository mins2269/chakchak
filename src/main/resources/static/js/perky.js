// 퍼키의 표정: 웃음, 깜빡임, 눈웃음, 윙크, 놀람이 차례로 돌아간다. 값은 프로토타입의 MOODS와 같다.
// data-mood="wow"면 놀란 얼굴을 유지하고 깜빡이기만 한다. 동작 줄이기를 켜면 처음 얼굴 그대로 둔다.
(() => {
    const faces = document.querySelectorAll('[data-perky]');
    if (faces.length === 0 || matchMedia('(prefers-reduced-motion: reduce)').matches) {
        return;
    }
    const dot = (x, rx) => `M${x - rx} 110a${rx} 9.4 0 1 0 ${rx * 2} 0a${rx} 9.4 0 1 0 ${-rx * 2} 0z`;
    const eye = (x, rx, kind) => kind === 'open'
        ? {d: dot(x, rx), fill: '#111', width: 0, glint: 1}
        : {d: kind === 'joy' ? `M${x - rx - 1} 113q${rx + 1}-12 ${rx * 2 + 2} 0` : `M${x - rx} 110q${rx} 6 ${rx * 2} 0`,
            fill: 'none', width: 4, glint: 0};
    const mouths = {
        smile: ['M111 131q13 13 25-1', 'none'],
        grin: ['M111 129q13 22 26-1z', '#06225c'],
        wow: ['M118 136a6 7 0 1 0 12 0a6 7 0 1 0 -12 0z', '#06225c']
    };
    const moods = [
        [1800, 'open', 'open', 'smile'], [160, 'shut', 'shut', 'smile'], [1500, 'open', 'open', 'smile'],
        [1400, 'joy', 'joy', 'grin'], [1600, 'open', 'open', 'smile'], [1100, 'open', 'joy', 'smile'],
        [1400, 'open', 'open', 'smile'], [1100, 'open', 'open', 'wow'], [160, 'shut', 'shut', 'smile']
    ];
    const surprised = [[2400, 'open', 'open', 'wow'], [160, 'shut', 'shut', 'wow']];

    function paint(svg, [, left, right, mouth]) {
        [['l', eye(100, 7.4, left)], ['r', eye(145, 5.6, right)]].forEach(([side, value]) => {
            const path = svg.querySelector('.perky-eye-' + side);
            path.setAttribute('d', value.d);
            path.setAttribute('fill', value.fill);
            path.setAttribute('stroke-width', value.width);
            svg.querySelector('.perky-glint-' + side).setAttribute('opacity', value.glint);
        });
        const path = svg.querySelector('.perky-mouth');
        path.setAttribute('d', mouths[mouth][0]);
        path.setAttribute('fill', mouths[mouth][1]);
    }

    faces.forEach(svg => {
        const list = svg.closest('[data-mood="wow"]') ? surprised : moods;
        let index = 0;
        const next = () => {
            index = (index + 1) % list.length;
            paint(svg, list[index]);
            setTimeout(next, list[index][0]);
        };
        paint(svg, list[0]);
        setTimeout(next, list[0][0]);
    });
})();
