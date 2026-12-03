// 5장씩 순서대로 보내고 성공·중복·실패 장수를 합산한다.
(() => {
    const BATCH_SIZE = 5;
    const MAX_FILE_BYTES = 10 * 1024 * 1024;
    // 서버의 촬영일 규칙과 같게 2000년 1월 1일(한국 시간) 이전은 이상한 값으로 본다.
    const EARLIEST_TIME = Date.parse('2000-01-01T00:00:00+09:00');

    const form = document.getElementById('upload-form');
    const input = document.getElementById('upload-files');
    const status = document.getElementById('upload-status');
    const messages = document.getElementById('upload-messages');
    const csrfHeader = document.querySelector('meta[name="_csrf_header"]').content;
    const csrfToken = document.querySelector('meta[name="_csrf"]').content;

    form.addEventListener('submit', event => event.preventDefault());

    input.addEventListener('change', async () => {
        const selected = Array.from(input.files);
        if (selected.length === 0) {
            return;
        }
        input.disabled = true;
        messages.replaceChildren();

        const total = {saved: 0, duplicated: 0, failed: 0};
        let files = selected.filter(file => {
            if (file.size <= MAX_FILE_BYTES) {
                return true;
            }
            total.failed++;
            addMessage(`${file.name}: 10MB를 넘습니다.`);
            return false;
        });

        // 촬영 시간 정보가 없는 사진은 묻고, 취소하면 그 사진만 뺀다.
        let excluded = 0;
        const untimed = files.filter(file => !hasTime(file));
        if (untimed.length > 0
                && !confirm(`${untimed.length}장은 촬영 시간 정보가 없어요. 업로드일로 저장할까요?`)) {
            files = files.filter(hasTime);
            excluded = untimed.length;
            untimed.forEach(file => addMessage(`${file.name}: 올리지 않았어요.`));
        }

        for (let start = 0; start < files.length; start += BATCH_SIZE) {
            status.textContent = `올리는 중… ${start} / ${files.length}`;
            const batch = files.slice(start, start + BATCH_SIZE);
            try {
                const response = await send(batch);
                total.saved += response.result.saved;
                total.duplicated += response.result.duplicated;
                total.failed += response.result.failed;
                response.result.duplicates.forEach(name => addMessage(`${name}: 이미 올린 사진이라 저장하지 않았어요.`));
                response.result.failures.forEach(addMessage);
                showSummary(response.summary);
            } catch (error) {
                // 남은 파일은 보내지 않고 실패로 센다.
                total.failed += files.length - start;
                addMessage(error.message);
                break;
            }
        }

        status.textContent = `성공 ${total.saved}장, 중복 ${total.duplicated}장, 실패 ${total.failed}장`
            + (excluded > 0 ? `, 제외 ${excluded}장` : '');
        input.value = '';
        input.disabled = false;
    });

    function hasTime(file) {
        return file.lastModified >= EARLIEST_TIME && file.lastModified <= Date.now();
    }

    async function send(batch) {
        const data = new FormData();
        batch.forEach(file => data.append('files', file));
        data.append('lastModified', batch.map(file => file.lastModified).join(','));

        let response;
        try {
            response = await fetch(form.action, {method: 'POST', headers: {[csrfHeader]: csrfToken}, body: data});
        } catch (error) {
            throw new Error('연결이 끊겼습니다. 다시 시도해 주세요.');
        }
        // 로그인이 풀리면 로그인 화면으로 이동하거나 403을 받는다.
        if (response.redirected || response.status === 403) {
            throw new Error('로그인 상태를 확인해야 합니다. 새로고침한 뒤 다시 올려 주세요.');
        }
        if (!response.ok) {
            throw new Error('업로드하지 못했습니다. 다시 시도해 주세요.');
        }
        return response.json();
    }

    function showSummary(summary) {
        document.getElementById('total-count').textContent = summary.total;
        document.getElementById('organized-count').textContent = summary.organized;
        document.getElementById('unorganized-count').textContent = summary.unorganized;
        document.getElementById('later-count').textContent = summary.later;
        showState(summary);
    }

    // 처음 올린 뒤에는 빈 상태의 문구를 바꾸고 모드 버튼을 쓸 수 있게 한다.
    function showState(summary) {
        document.getElementById('home-counts').hidden = summary.total === 0;
        const none = document.getElementById('empty-none');
        if (none) {
            none.hidden = summary.total > 0;
            document.getElementById('empty-unsorted').hidden = summary.total === 0;
        }
        document.querySelectorAll('.mode').forEach(link => {
            if (summary.unorganized > 0) {
                link.setAttribute('href', link.dataset.href);
                link.removeAttribute('aria-disabled');
            } else {
                link.removeAttribute('href');
                link.setAttribute('aria-disabled', 'true');
            }
        });
    }

    function addMessage(text) {
        const item = document.createElement('li');
        item.textContent = text;
        messages.append(item);
    }
})();
