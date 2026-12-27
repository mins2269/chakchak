// 아래에서 올라오는 선택 창. data-sheet-open 버튼이 연다. 바깥을 누르거나 Esc로 닫고, 닫으면 연 버튼으로 포커스를 돌려준다.
(() => {
    // 아이폰은 touchstart를 듣는 곳이 있어야 누를 때의 눌림(:active)을 보여준다.
    document.addEventListener('touchstart', () => {}, {passive: true});

    document.querySelectorAll('.sheet-layer').forEach(layer => {
        const sheet = layer.querySelector('[role="dialog"]');
        let opener = null;
        // 시트가 열린 동안에는 뒤의 화면을 누르거나 포커스를 옮길 수 없다.
        const behind = () => Array.from(document.body.children).filter(element => element !== layer);

        function open(button) {
            opener = button;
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
            if (restoreFocus && opener) {
                opener.focus({preventScroll: true});
            }
        }

        document.querySelectorAll(`[data-sheet-open="${layer.id}"]`)
            .forEach(button => button.addEventListener('click', () => open(button)));
        layer.querySelectorAll('[data-sheet-close]').forEach(element => element.addEventListener('click', () => close(true)));
        layer.addEventListener('sheet-close', () => close(true));
        // 조건에 따라 스크립트가 여는 창. detail은 닫을 때 포커스를 돌려줄 버튼
        layer.addEventListener('sheet-open', event => open(event.detail));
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
