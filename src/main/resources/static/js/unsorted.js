// 미정리: 모두 정리하기와 고른 사진 정리하기. 퍼키에게 맡기면 분석할 수 있는 장수를 먼저 확인한다.
(() => {
    const layer = document.getElementById('ask-sheet');
    const note = document.getElementById('ask-note');
    const ai = document.getElementById('ask-ai');
    const boxes = Array.from(document.querySelectorAll('#select-form input[name="item"]:not(:disabled)'));
    let ids = [];
    // 일부만 분석할 수 있다고 알린 뒤 한 번 더 누르면 그만큼 보낸다.
    let confirmed = null;

    function ask(chosen, opener) {
        ids = chosen.map(box => box.value);
        confirmed = null;
        note.hidden = true;
        ai.hidden = false;
        ai.textContent = '퍼키에게 맡기기';
        layer.dispatchEvent(new CustomEvent('sheet-open', {detail: opener}));
    }

    const all = document.getElementById('organize-all');
    all?.addEventListener('click', () => ask(boxes, all));
    const picked = document.getElementById('organize-picked');
    picked.addEventListener('click', () => ask(boxes.filter(box => box.checked), picked));

    document.getElementById('ask-manual').addEventListener('click', () => {
        location.href = '/organize?from=unsorted&' + ids.map(id => 'pick=' + id).join('&');
    });

    function submit(items) {
        const form = document.getElementById('ai-form');
        form.querySelectorAll('[name="item"]').forEach(input => input.remove());
        items.forEach(id => {
            const input = document.createElement('input');
            input.type = 'hidden';
            input.name = 'item';
            input.value = id;
            form.append(input);
        });
        form.submit();
    }

    function say(text, ...keys) {
        emphasize(note, text, ...keys);
        note.hidden = false;
    }

    ai.addEventListener('click', async () => {
        if (confirmed) {
            submit(confirmed);
            return;
        }
        ai.disabled = true;
        try {
            const response = await fetch('/ai/plan?' + ids.map(id => 'pick=' + id).join('&'), {redirect: 'error'});
            if (!response.ok) {
                throw new Error(String(response.status));
            }
            const plan = await response.json();
            if (plan.items.length === 0) {
                ai.hidden = true;
                say(plan.remainingToday === 0
                    ? '오늘 AI 분석 한도를 다 썼어요. 직접 정리하거나 내일 다시 이용해 주세요.'
                    : 'AI로 분석할 수 있는 사진이 없어요. 직접 정리해 주세요.',
                    plan.remainingToday === 0 ? '한도' : '사진', '직접 정리');
            } else if (plan.items.length < plan.requested) {
                confirmed = plan.items;
                ai.textContent = `${plan.items.length}장 맡기기`;
                say(`${plan.requested}장 중 ${plan.items.length}장만 분석할 수 있어요.`, `${plan.items.length}장만`);
            } else {
                submit(plan.items);
            }
        } catch (error) {
            say('지금은 확인할 수 없어요. 새로고침한 뒤 다시 해 주세요.', '새로고침');
        } finally {
            ai.disabled = false;
        }
    });
})();
