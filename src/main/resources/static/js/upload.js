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
    const toast = document.getElementById('upload-toast');
    const detail = document.getElementById('upload-detail');
    const dismiss = document.getElementById('upload-toast-close');
    const TOAST_MS = 4000;
    let hideTimer = null;
    const csrfHeader = document.querySelector('meta[name="_csrf_header"]').content;
    const csrfToken = document.querySelector('meta[name="_csrf"]').content;

    form.addEventListener('submit', event => event.preventDefault());
    dismiss.addEventListener('click', () => toast.hidden = true);

    input.addEventListener('change', async () => {
        const selected = Array.from(input.files);
        if (selected.length === 0) {
            return;
        }
        input.disabled = true;
        messages.replaceChildren();
        showToast('올리는 중…');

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
            showToast(`올리는 중… ${start} / ${files.length}`);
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

        finishToast(`성공 ${total.saved}장, 중복 ${total.duplicated}장, 실패 ${total.failed}장`
            + (excluded > 0 ? `, 제외 ${excluded}장` : ''));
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

    // 올린 뒤에는 미정리 장수, 빈 상태의 문구, 두 버튼의 주·보조를 바로 맞춘다.
    function showSummary(summary) {
        document.getElementById('unorganized-count').textContent = summary.unorganized;
        document.getElementById('home-counts').hidden = summary.total === 0;
        const none = document.getElementById('empty-none');
        if (none) {
            none.hidden = summary.total > 0;
            document.getElementById('empty-unsorted').hidden = summary.total === 0;
        }
        document.getElementById('sort-open').disabled = summary.unorganized === 0;
        document.getElementById('upload-button').classList.toggle('btn-secondary', summary.unorganized > 0);
    }

    function showToast(text) {
        clearTimeout(hideTimer);
        status.textContent = text;
        detail.hidden = dismiss.hidden = true;
        toast.hidden = false;
        // 앞서 보여준 적용 안내와 겹치지 않게 한다.
        document.querySelectorAll('.toast[data-timeout]').forEach(other => other.hidden = true);
    }

    // 파일별 안내가 있으면 읽을 수 있게 남겨 두고, 없으면 잠시 뒤 사라진다.
    function finishToast(text) {
        showToast(text);
        if (messages.children.length > 0) {
            detail.hidden = dismiss.hidden = false;
        } else {
            hideTimer = setTimeout(() => toast.hidden = true, TOAST_MS);
        }
    }

    function addMessage(text) {
        const item = document.createElement('li');
        item.textContent = text;
        messages.append(item);
    }
})();
