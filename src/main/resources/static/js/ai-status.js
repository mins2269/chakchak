// 분석이 끝날 때까지 상태를 다시 읽는다. 실패가 있으면 서버가 그린 실패 화면을, 없으면 최종 확인을 연다.
(() => {
    const root = document.getElementById('ai-status');
    if (!root) {
        return;
    }
    const error = document.getElementById('status-error');

    function poll() {
        fetch(root.dataset.url, {headers: {'Accept': 'application/json'}, redirect: 'error'})
            .then(response => {
                if (!response.ok) {
                    throw new Error('status ' + response.status);
                }
                return response.json();
            })
            .then(status => {
                if (status.analyzing > 0) {
                    setTimeout(poll, 2000);
                } else if (status.failed === 0 && status.reviewReady > 0) {
                    location.replace('/ai/review');
                } else {
                    location.reload();
                }
            })
            .catch(() => {
                error.hidden = false;
            });
    }

    setTimeout(poll, 1500);
})();
