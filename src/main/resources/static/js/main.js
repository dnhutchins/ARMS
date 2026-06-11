/** ARMS — Attestation & Recertification Management System */

document.addEventListener('DOMContentLoaded', function () {
    // Auto-dismiss alerts after 5 seconds
    var alerts = document.querySelectorAll('.alert-arms:not(.alert-permanent)');
    alerts.forEach(function (alert) {
        setTimeout(function () {
            alert.style.transition = 'opacity 300ms ease';
            alert.style.opacity = '0';
            setTimeout(function () { alert.remove(); }, 300);
        }, 5000);
    });

    // Confirm delete actions
    document.querySelectorAll('form[method="post"] button[type="submit"], form[method="post"] input[type="submit"]').forEach(function (btn) {
        if (btn.getAttribute('data-confirm') === 'false') return;
        btn.addEventListener('click', function (e) {
            if (this.closest('form').querySelector('[name="_method"]')?.value === 'delete') {
                if (!confirm('Are you sure you want to delete this item?')) {
                    e.preventDefault();
                    e.stopPropagation();
                    return false;
                }
            }
        });
    });

    // Select all / deselect all for multi-select
    document.querySelectorAll('[data-select-all]').forEach(function (checkbox) {
        checkbox.addEventListener('change', function () {
            var target = document.querySelector(this.getAttribute('data-select-all'));
            if (!target || !target.multiple) return;
            var options = target.querySelectorAll('option');
            options.forEach(function (opt) { opt.selected = this.checked; }.bind(this));
        });
    });

    // Copy to clipboard for idempotency keys
    document.querySelectorAll('[data-copy-to-clipboard]').forEach(function (btn) {
        btn.addEventListener('click', function () {
            var target = document.querySelector(this.getAttribute('data-copy-to-clipboard'));
            if (target) {
                navigator.clipboard.writeText(target.textContent || target.value).then(function () {
                    var originalText = this.textContent;
                    this.textContent = 'Copied!';
                    setTimeout(function () { btn.textContent = originalText; }.bind(btn), 1500);
                }.bind(this));
            }
        });
    });
});
