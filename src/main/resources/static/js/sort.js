// 사용자 모드: 한 장씩 보여주고, 입력이 바뀌면 서버에 임시 저장한다.
(() => {
    const SAVE_DELAY_MS = 600;
    const SWIPE_MIN_PX = 60;

    const root = document.getElementById('sort');
    if (!root) {
        return;
    }
    const csrfHeader = document.querySelector('meta[name="_csrf_header"]').content;
    const csrfToken = document.querySelector('meta[name="_csrf"]').content;
    const previous = document.getElementById('previous');
    const next = document.getElementById('next');
    const stop = document.getElementById('stop');
    const result = document.getElementById('result');

    const saveStatus = document.getElementById('save-status');
    const SAVED_MS = 1800;
    let saveStatusTimer = null;
    const photos = Array.from(root.querySelectorAll('.photo-card'));
    photos.forEach(fitToPhoto);
    const items = Array.from(root.querySelectorAll('.item')).map(createItem);
    let current = Number(root.dataset.start);
    show(current);

    previous.addEventListener('click', () => show(current - 1));
    next.addEventListener('click', () => show(current + 1));

    stop.addEventListener('click', () => leave(root.dataset.stopUrl));
    result.addEventListener('click', () => leave(root.dataset.resultUrl));

    // 저장하지 못한 입력이 있으면 나가지 않고 그 항목을 보여준다.
    async function leave(url) {
        stop.disabled = result.disabled = true;
        await Promise.all(items.map(item => item.flush()));
        const unsaved = items.findIndex(item => item.isDirty());
        if (unsaved < 0) {
            location.href = url;
            return;
        }
        show(unsaved);
        stop.disabled = result.disabled = false;
    }

    window.addEventListener('beforeunload', event => {
        if (items.some(item => item.isDirty())) {
            items.forEach(item => item.flush());
            event.preventDefault();
        }
    });

    // 브라우저의 뒤로 가기로 돌아오면 버튼을 다시 쓸 수 있게 한다.
    window.addEventListener('pageshow', () => stop.disabled = result.disabled = false);

    // 스와이프는 이동만 한다. 입력칸에서 시작한 동작은 제외한다.
    let touchStart = null;
    root.addEventListener('touchstart', event => {
        const ignored = event.touches.length !== 1 || event.target.closest('input, textarea, button, label');
        touchStart = ignored ? null : {x: event.touches[0].clientX, y: event.touches[0].clientY};
    }, {passive: true});
    root.addEventListener('touchend', event => {
        if (!touchStart) {
            return;
        }
        const dx = event.changedTouches[0].clientX - touchStart.x;
        const dy = event.changedTouches[0].clientY - touchStart.y;
        touchStart = null;
        if (Math.abs(dx) >= SWIPE_MIN_PX && Math.abs(dx) > Math.abs(dy) * 2) {
            show(current + (dx < 0 ? 1 : -1));
        }
    }, {passive: true});

    function show(index) {
        if (index < 0 || index >= items.length) {
            return;
        }
        items[current].flush();
        current = index;
        items.forEach((item, i) => item.element.hidden = i !== current);
        photos.forEach((photo, i) => photo.hidden = i !== current);
        document.getElementById('position').textContent = `${current + 1} / ${items.length}`;
        previous.disabled = current === 0;
        next.disabled = current === items.length - 1;
    }

    // 카드의 비율을 사진에 맞춘다. 크기는 CSS가 남는 공간에 맞춘다.
    function fitToPhoto(card) {
        const image = card.querySelector('img');
        const apply = () => {
            if (image.naturalWidth > 0) {
                card.style.setProperty('--ratio', image.naturalWidth / image.naturalHeight);
            }
        };
        image.addEventListener('load', apply);
        apply();
    }

    // 화면 아래에 잠깐 띄운다. 저장하지 못한 안내는 남겨 둔다.
    function showSaveStatus(text, keep) {
        clearTimeout(saveStatusTimer);
        saveStatus.textContent = text;
        if (!keep) {
            saveStatusTimer = setTimeout(() => saveStatus.textContent = '', SAVED_MS);
        }
    }

    function createItem(element) {
        const note = document.getElementById(element.dataset.note);
        const tags = note.querySelector('.tags');
        const memo = note.querySelector('.memo');
        const noteError = note.querySelector('.note-error');
        const noteDone = note.querySelector('.note-done');
        const preview = element.querySelector('.note-preview');
        const radios = Array.from(element.querySelectorAll('.category'));
        const actionButtons = Array.from(element.querySelectorAll('.action'));
        const notice = element.querySelector('.notice');
        const expiry = element.querySelector('.expiry-row');

        let action = element.dataset.action;
        let changed = 0;    // 입력이 바뀐 횟수
        let saved = 0;      // 서버에 저장한 시점의 횟수
        let timer = null;
        let queue = Promise.resolve();  // 저장은 순서대로 보낸다.

        // 고른 폴더를 다시 누르면 선택이 풀린다.
        let chosen = radios.find(radio => radio.checked) || null;
        radios.forEach(radio => radio.addEventListener('click', () => {
            if (chosen === radio) {
                radio.checked = false;
                chosen = null;
            } else {
                chosen = radio;
            }
            edit(0);
        }));
        // 저장하지 못하면 창을 연 채 이유를 보여준다. 바깥을 눌러 닫을 수는 있다.
        noteDone.addEventListener('click', async () => {
            noteDone.disabled = true;
            await flush();
            noteDone.disabled = false;
            if (saved === changed) {
                note.dispatchEvent(new Event('sheet-close'));
            }
        });
        tags.addEventListener('keydown', event => {
            if (event.key === 'Enter' && !event.isComposing) {
                event.preventDefault();
                noteDone.click();
            }
        });
        expiry.addEventListener('expiry-change', () => edit(0));
        [tags, memo].forEach(field => {
            field.addEventListener('input', () => edit(SAVE_DELAY_MS));
            field.addEventListener('change', flush);
        });
        // 같은 버튼을 다시 누르면 취소한다.
        actionButtons.forEach(button => button.addEventListener('click', () => {
            action = action === button.dataset.action ? 'ORGANIZE' : button.dataset.action;
            edit(0);
        }));
        render();

        function edit(delay) {
            changed++;
            render();
            clearTimeout(timer);
            timer = setTimeout(flush, delay);
        }

        function render() {
            actionButtons.forEach(button => {
                const selected = action === button.dataset.action;
                const label = button.dataset.action === 'LATER' ? '나중에' : '삭제';
                button.setAttribute('aria-pressed', String(selected));
                button.querySelector('.act-text').textContent = selected ? `${label} 취소` : label;
            });
            expiry.hidden = !radios.some(radio => radio.checked && radio.dataset.alert === 'true');
            const parts = window.tagChips.chips(tags.value);
            const written = memo.value.trim().replace(/\s+/g, ' ');
            if (written) {
                const text = document.createElement('span');
                text.className = 'note-memo';
                text.textContent = written;
                parts.push(text);
            }
            preview.replaceChildren(...(parts.length ? parts : ['태그·메모 추가']));
            preview.parentElement.classList.toggle('filled', parts.length > 0);
            const hasText = tags.value.trim() !== '' || memo.value.trim() !== '';
            if (action === 'LATER') {
                notice.textContent = "'나중에'로 선택했어요.";
            } else if (action === 'DELETE') {
                notice.textContent = '삭제로 선택했어요. 정리를 적용할 때 삭제해요.';
            } else if (hasText && !radios.some(radio => radio.checked)) {
                notice.textContent = '폴더를 골라 주세요.';
            } else {
                notice.textContent = '';
            }
        }

        function flush() {
            clearTimeout(timer);
            queue = queue.then(save);
            return queue;
        }

        async function save() {
            if (saved === changed) {
                return;
            }
            const sending = changed;
            const category = radios.find(radio => radio.checked);
            try {
                await send({
                    categoryId: category ? Number(category.value) : null,
                    tags: tags.value,
                    memo: memo.value,
                    action,
                    expiryChoice: expiry.dataset.choice || null,
                    expiryDate: expiry.dataset.date || null
                });
                saved = sending;
                noteError.hidden = true;
                showSaveStatus('임시 저장했어요.', false);
            } catch (error) {
                noteError.textContent = `저장하지 못했어요. ${error.message}`;
                noteError.hidden = false;
                showSaveStatus(noteError.textContent, true);
            }
        }

        async function send(draft) {
            let response;
            try {
                response = await fetch(element.dataset.url, {
                    method: 'PUT',
                    headers: {'Content-Type': 'application/json', [csrfHeader]: csrfToken},
                    body: JSON.stringify(draft),
                    keepalive: true
                });
            } catch (error) {
                throw new Error('연결이 끊겼습니다.');
            }
            // 로그인이 풀리면 로그인 화면으로 이동하거나 403을 받는다.
            if (response.redirected || response.status === 403) {
                throw new Error('로그인 상태를 확인해야 합니다. 새로고침해 주세요.');
            }
            if (response.status === 400 || response.status === 409) {
                const body = await response.json().catch(() => ({}));
                throw new Error(body.message || '입력값을 확인해 주세요.');
            }
            if (response.status === 404) {
                throw new Error('스크린샷이나 폴더가 없습니다. 새로고침해 주세요.');
            }
            if (!response.ok) {
                throw new Error('다시 시도해 주세요.');
            }
        }

        return {element, flush, isDirty: () => saved !== changed};
    }
})();
