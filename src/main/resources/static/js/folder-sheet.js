// 폴더 창: 새 폴더와 고치기를 한 창에서 한다. 삭제는 확인창을 거친다.
(() => {
    const layer = document.getElementById('folder-sheet');
    if (!layer) {
        return;
    }
    const form = document.getElementById('folder-form');
    const deleteButton = document.getElementById('folder-delete');
    const deleteLayer = document.getElementById('folder-delete-sheet');
    const createUrl = form.dataset.create;
    let current = null;

    function fillDelete(data) {
        document.getElementById('folder-delete-count').textContent = data.count;
        document.getElementById('folder-delete-form').setAttribute('action', `${createUrl}/${data.id}/delete`);
    }

    document.querySelectorAll('[data-sheet-open="folder-sheet"]').forEach(button => button.addEventListener('click', () => {
        const data = button.dataset;
        const editing = data.id !== undefined;
        current = button;
        form.reset();
        form.setAttribute('action', editing ? `${createUrl}/${data.id}` : createUrl);
        form.elements.name.value = editing ? data.name : '';
        form.elements.alert.checked = editing && data.alert === 'true';
        form.querySelectorAll('input[name="icon"]').forEach(icon => icon.checked = icon.value === (data.icon ?? 'folder'));
        document.getElementById('folder-heading').textContent = editing ? '폴더 편집' : '새 폴더';
        document.getElementById('folder-submit').textContent = editing ? '저장' : '만들기';
        deleteButton.hidden = !editing;
    }));

    deleteButton.addEventListener('click', () => {
        fillDelete(current.dataset);
        layer.dispatchEvent(new CustomEvent('sheet-close'));
        deleteLayer.dispatchEvent(new CustomEvent('sheet-open', {detail: current}));
    });

    document.querySelectorAll('[data-sheet-open="folder-delete-sheet"]')
        .forEach(button => button.addEventListener('click', () => fillDelete(button.dataset)));
})();
