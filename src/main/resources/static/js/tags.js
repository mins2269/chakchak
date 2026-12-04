// 태그 입력을 나누고 "#태그" 칩으로 보여준다. 규칙은 서버(TagNames)와 같다. 개수와 글자 수는 서버가 확인한다.
window.tagChips = (() => {
    function names(input) {
        const result = [];
        input.replace(/(^|[\s,])#+/g, '$1,').split(',').map(name => name.trim()).filter(Boolean).forEach(name => {
            if (!result.some(other => other.toLowerCase() === name.toLowerCase())) {
                result.push(name);
            }
        });
        return result;
    }

    function chip(name) {
        const element = document.createElement('span');
        element.className = 'tag';
        element.textContent = `#${name}`;
        return element;
    }

    return {names, chips: input => names(input).map(chip)};
})();
