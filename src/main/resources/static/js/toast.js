// 정해진 시간이 지나면 사라지는 알림
document.querySelectorAll('.toast[data-timeout]').forEach(toast => {
    setTimeout(() => toast.hidden = true, Number(toast.dataset.timeout));
});
