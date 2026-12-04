// 입력이 0.3초 멈추거나 검색 키를 누르면, 폴더 칩을 누르면 바로 검색한다.
// 검색어는 주소에 넣지 않는다. 뒤로 가기용으로 이 방문 기록(history.state)에 두고,
// 상세에서 저장한 뒤 '‹ 검색'으로 올 때를 위해 이 탭의 sessionStorage에도 잠깐 둔다. 목록으로 남기지 않는다.
(() => {
    const form = document.getElementById('search-form');
    const input = document.getElementById('search-input');
    const results = document.getElementById('search-results');
    const guide = document.getElementById('search-guide');
    const failure = document.getElementById('search-error');
    const main = document.querySelector('main');
    const chips = form.querySelector('.search-folders .chips');
    const folder = () => chips.querySelector('input:checked').value;
    const token = document.querySelector('meta[name="_csrf"]').content;
    const header = document.querySelector('meta[name="_csrf_header"]').content;
    const KEY = 'search';
    const MIN = 2;
    let timer = null;
    let latest = 0;
    let shown = null;

    const store = value => {
        try {
            if (value) {
                sessionStorage.setItem(KEY, JSON.stringify(value));
            } else {
                sessionStorage.removeItem(KEY);
            }
        } catch (error) {
            // 저장하지 못해도 검색은 된다.
        }
    };

    function remember() {
        const state = {q: input.value, folder: folder(), top: main.scrollTop, left: chips.scrollLeft};
        history.replaceState(state, '', location.pathname);
        store(state);
    }

    async function search() {
        clearTimeout(timer);
        const query = input.value.trim();
        const chosen = folder();
        const wanted = `${chosen}\n${query}`;
        if (wanted === shown) {
            return;
        }
        const turn = ++latest;
        failure.hidden = true;
        if (!chosen && Array.from(query.replace(/(^|\s)#+/g, '$1').trim()).length < MIN) {
            shown = wanted;
            results.replaceChildren(guide.content.cloneNode(true));
            remember();
            return;
        }
        try {
            const response = await fetch(form.dataset.url, {
                method: 'POST',
                headers: {[header]: token},
                body: new URLSearchParams(chosen ? {q: query, folder: chosen} : {q: query}),
                credentials: 'same-origin'
            });
            if (!response.ok || response.redirected) {
                throw new Error('status ' + response.status);
            }
            const html = await response.text();
            // 늦게 도착한 이전 검색의 결과는 버린다.
            if (turn !== latest) {
                return;
            }
            shown = wanted;
            results.innerHTML = html;
            main.scrollTop = 0;
            remember();
        } catch (error) {
            if (turn === latest) {
                failure.hidden = false;
            }
        }
    }

    input.addEventListener('input', () => {
        clearTimeout(timer);
        timer = setTimeout(search, 300);
    });
    chips.addEventListener('change', search);
    form.addEventListener('submit', event => {
        event.preventDefault();
        search().then(() => input.blur());
    });
    document.getElementById('search-cancel').addEventListener('click', () => {
        input.value = '';
        chips.querySelector('input').checked = true;
        history.replaceState(null, '', location.pathname);
        store(null);
    });
    // 결과를 누를 때 보던 위치를 남긴다.
    results.addEventListener('click', remember);
    window.addEventListener('pagehide', () => {
        if (input.value || folder()) {
            remember();
        }
    });
    // 브라우저가 보관한 화면으로 돌아오면 그사이 바뀐 결과를 다시 읽는다.
    window.addEventListener('pageshow', event => {
        if (event.persisted) {
            restore({q: input.value, folder: folder(), top: main.scrollTop, left: chips.scrollLeft});
        }
    });

    async function restore(state) {
        input.value = state.q;
        // 그사이 지운 폴더면 '전체'로 찾는다.
        const radio = Array.from(chips.querySelectorAll('input')).find(other => other.value === (state.folder || ''));
        (radio || chips.querySelector('input')).checked = true;
        chips.scrollLeft = state.left || 0;
        shown = null;
        input.blur();
        await search();
        results.style.visibility = '';
        main.scrollTop = state.top || 0;
    }

    let saved = history.state;
    if (!saved && location.hash === '#return') {
        try {
            saved = JSON.parse(sessionStorage.getItem(KEY));
        } catch (error) {
            saved = null;
        }
    }
    if (saved && (saved.q || saved.folder)) {
        // 결과를 다시 읽는 동안 입력 전 안내가 비치지 않게 한다.
        results.style.visibility = 'hidden';
        restore(saved);
    } else {
        history.replaceState(null, '', location.pathname);
        store(null);
        input.focus();
    }
})();
