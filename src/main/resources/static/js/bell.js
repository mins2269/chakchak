// 보관함: 폴더의 종을 누르면 탭바 위에 안내를 띄운다. 5초 뒤나 바깥을 누르면 닫힌다.
(() => {
    const note = document.getElementById('bell-note');
    const name = document.getElementById('bell-folder');
    let timer = null;

    function close() {
        clearTimeout(timer);
        note.hidden = true;
    }

    // 안내 안에 포커스가 있는 동안에는 닫지 않는다.
    function wait() {
        clearTimeout(timer);
        timer = setTimeout(() => note.contains(document.activeElement) ? wait() : close(), 5000);
    }

    document.querySelectorAll('.folder-bell').forEach(bell => bell.addEventListener('click', event => {
        name.textContent = bell.dataset.folder;
        note.hidden = false;
        wait();
        bell.classList.add('tapped');
        setTimeout(() => bell.classList.remove('tapped'), 400);
        // 키보드로 눌렀으면 바로 '알림 설정'을 누를 수 있게 한다. detail이 0이면 키보드다.
        if (event.detail === 0) {
            note.querySelector('a').focus();
        }
    }));

    document.addEventListener('click', event => {
        if (!note.hidden && !note.contains(event.target) && !event.target.closest('.folder-bell')) {
            close();
        }
    });
    document.addEventListener('keydown', event => {
        if (event.key === 'Escape') {
            close();
        }
    });
    window.addEventListener('pageshow', event => event.persisted && close());
})();
