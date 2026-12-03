// 아래에서 올라오는 선택 창. 바깥을 누르거나 Esc로 닫고, 닫으면 연 버튼으로 포커스를 돌려준다.
(() => {
    document.querySelectorAll('[data-sheet-open]').forEach(opener => {
        const layer = document.getElementById(opener.dataset.sheetOpen);
        if (!layer) {
            return;
        }
        const sheet = layer.querySelector('[role="dialog"]');
        // 시트가 열린 동안에는 뒤의 화면을 누르거나 포커스를 옮길 수 없다.
        const behind = () => Array.from(document.body.children).filter(element => element !== layer);

        function open() {
            layer.hidden = false;
            document.body.classList.add('sheet-open');
            behind().forEach(element => element.inert = true);
            sheet.focus({preventScroll: true});
        }

        function close(restoreFocus) {
            if (layer.hidden) {
                return;
            }
            layer.hidden = true;
            document.body.classList.remove('sheet-open');
            behind().forEach(element => element.inert = false);
            if (restoreFocus) {
                opener.focus({preventScroll: true});
            }
        }

        opener.addEventListener('click', open);
        layer.querySelectorAll('[data-sheet-close]').forEach(element => element.addEventListener('click', () => close(true)));
        document.addEventListener('keydown', event => {
            if (event.key === 'Escape' && !layer.hidden) {
                event.preventDefault();
                close(true);
            }
        });
        // 뒤로 가기로 돌아오면 닫힌 상태로 보여준다.
        window.addEventListener('pageshow', event => {
            if (event.persisted) {
                close(false);
            }
        });
    });
})();
