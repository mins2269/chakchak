// 한 장씩 정리하기. [완료]·[나중에]·[삭제]는 누를 때마다 서버에 저장하고 다음 장으로 넘어간다.
(() => {
    const root = document.getElementById('organize');
    const forms = Array.from(root.querySelectorAll('.organize-item'));
    if (forms.length === 0) {
        return;
    }
    const token = document.querySelector('meta[name="_csrf"]').content;
    const header = document.querySelector('meta[name="_csrf_header"]').content;
    const count = document.getElementById('organize-count');
    const back = document.getElementById('organize-back');
    const sheet = document.getElementById('delete-sheet');
    const fromUnsorted = root.dataset.from === 'unsorted';
    // 장마다 마지막으로 한 일: 'done', 'later', 'deleted'
    const results = new Map();
    let index = 0;
    let busy = false;

    const today = () => new Date().toLocaleDateString('sv-SE', {timeZone: 'Asia/Seoul'});

    function refresh(form) {
        const chosen = form.querySelector('input[name="categoryId"]:checked');
        const alert = chosen !== null && chosen.dataset.alert === 'true';
        const field = form.querySelector('.expiry-field');
        field.hidden = !alert;
        const date = field.querySelector('input').value;
        form.querySelector('.past-date').hidden = !(alert && date !== '' && date < today());
    }

    function show(next) {
        forms.forEach((form, at) => form.hidden = at !== next);
        index = next;
        count.textContent = forms.length > 1 ? ` · ${index + 1} / ${forms.length}` : '';
        refresh(forms[index]);
        window.scrollTo(0, 0);
    }

    // 지운 사진은 건너뛴다.
    function step(from, direction) {
        for (let at = from + direction; at >= 0 && at < forms.length; at += direction) {
            if (results.get(forms[at]) !== 'deleted') {
                return at;
            }
        }
        return -1;
    }

    function finish() {
        const values = Array.from(results.values());
        if (fromUnsorted) {
            location.replace('/archive/unsorted' + (values.includes('done') ? '?organized=true' : ''));
        } else if (values.includes('done')) {
            const ids = forms.filter(form => results.get(form) !== 'deleted').map(form => 'item=' + form.dataset.id);
            location.replace('/organize/done?' + ids.join('&'));
        } else {
            location.replace(values.includes('later') ? '/?skipped=true' : '/');
        }
    }

    function advance() {
        const next = step(index, 1);
        if (next < 0) {
            finish();
        } else {
            show(next);
        }
    }

    async function send(form, path, body, result) {
        if (busy) {
            return;
        }
        busy = true;
        const error = form.querySelector('.alert');
        error.hidden = true;
        try {
            const response = await fetch(`/organize/${form.dataset.id}${path}`, {
                method: 'POST', headers: {[header]: token}, body, redirect: 'error'
            });
            if (response.ok) {
                results.set(form, result);
                advance();
            } else {
                const data = await response.json().catch(() => null);
                show(index);
                error.textContent = data?.message ?? '저장하지 못했어요. 새로고침한 뒤 다시 해 주세요.';
                error.hidden = false;
            }
        } catch (e) {
            error.textContent = '저장하지 못했어요. 연결을 확인하거나 다시 로그인해 주세요.';
            error.hidden = false;
        } finally {
            busy = false;
        }
    }

    forms.forEach(form => {
        form.addEventListener('change', () => refresh(form));
        form.addEventListener('submit', event => {
            event.preventDefault();
            send(form, '', new URLSearchParams(new FormData(form)), 'done').then(() => {
                const date = form.elements.expiryDate.value;
                if (results.get(form) === 'done' && !form.querySelector('.expiry-field').hidden) {
                    form.dataset.pending = String(date !== '' && date >= today());
                }
            });
        });
        form.querySelector('.organize-later').addEventListener('click', () => {
            send(form, '/later', new URLSearchParams(new FormData(form)), 'later');
        });
        form.querySelector('.organize-delete').addEventListener('click', () => {
            document.getElementById('delete-warning').hidden = form.dataset.pending !== 'true';
        });
    });

    document.getElementById('delete-yes').addEventListener('click', () => {
        const form = forms[index];
        sheet.dispatchEvent(new CustomEvent('sheet-close'));
        send(form, '/delete', new URLSearchParams({deleteAck: form.dataset.pending === 'true' ? '1' : '0'}), 'deleted');
    });

    back.addEventListener('click', event => {
        const previous = step(index, -1);
        if (previous >= 0) {
            event.preventDefault();
            show(previous);
        }
    });

    show(0);
})();
