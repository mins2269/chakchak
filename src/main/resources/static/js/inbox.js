// 알림 탭의 줄마다 있는 버튼: 누른 줄의 주소를 아래 창의 form에 넣는다.
(() => {
    document.querySelectorAll('button[data-action]').forEach(button => button.addEventListener('click', () => {
        document.querySelector(`#${button.dataset.sheetOpen} form`).action = button.dataset.action;
    }));
})();
