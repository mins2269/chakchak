// 안내 문장에서 핵심 말을 굵게 넣는다. keys는 문장에 나오는 순서다. HTML로 해석하지 않는다.
window.emphasize = (element, text, ...keys) => {
    const parts = [];
    let rest = text;
    keys.forEach(key => {
        const at = rest.indexOf(key);
        if (at < 0) {
            return;
        }
        const strong = document.createElement('b');
        strong.textContent = key;
        parts.push(rest.slice(0, at), strong);
        rest = rest.slice(at + key.length);
    });
    element.replaceChildren(...parts, rest);
};
