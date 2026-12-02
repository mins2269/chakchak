// 분석이 끝날 때까지 몇 초마다 상태를 다시 읽는다. 읽지 못해도 새로고침 링크로 확인할 수 있다.
(function () {
    const root = document.getElementById('ai-status');
    if (!root) {
        return;
    }
    const summary = document.getElementById('status-summary');
    let timer = null;

    function render(status) {
        summary.textContent = '분석 중 ' + status.analyzing + '장 · 확인할 수 있는 것 '
                + status.reviewReady + '장 · 실패 ' + status.failed + '장';
        status.items.forEach(function (item) {
            const row = root.querySelector('li[data-id="' + item.id + '"] .item-message');
            const manual = root.querySelector('li[data-id="' + item.id + '"] .manual');
            if (row) {
                row.textContent = item.message;
            }
            if (manual) {
                manual.hidden = item.progress !== 'FAILED';
            }
        });
        const reviewLink = document.getElementById('review-link');
        if (reviewLink) {
            reviewLink.hidden = status.reviewReady === 0;
        }
    }

    function poll() {
        fetch(root.dataset.url, {headers: {'Accept': 'application/json'}, credentials: 'same-origin'})
            .then(function (response) {
                if (!response.ok) {
                    throw new Error('status ' + response.status);
                }
                return response.json();
            })
            .then(function (status) {
                render(status);
                if (status.analyzing > 0) {
                    timer = setTimeout(poll, 3000);
                }
            })
            .catch(function () {
                summary.textContent = '상태를 불러오지 못했어요. 새로고침해 주세요.';
            });
    }

    if (/분석 중 [1-9]/.test(summary.textContent)) {
        timer = setTimeout(poll, 3000);
    }
})();
