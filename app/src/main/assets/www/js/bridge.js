(function () {
  const pending = new Map();
  let seq = 1;

  window.__onAndroidResponse = function (reqId, ok, payloadJson, errMsg) {
    const entry = pending.get(reqId);
    if (!entry) return;
    pending.delete(reqId);
    if (ok) {
      try {
        entry.resolve(payloadJson ? JSON.parse(payloadJson) : {});
      } catch (e) {
        entry.resolve(payloadJson);
      }
    } else {
      entry.reject(new Error(errMsg || 'حدث خطأ غير متوقع'));
    }
  };

  window.NativeAPI = {
    call(action, params) {
      return new Promise((resolve, reject) => {
        if (!window.AndroidBridge || typeof window.AndroidBridge.dispatch !== 'function') {
          reject(new Error('جسر النظام غير متاح'));
          return;
        }
        const reqId = 'req_' + (seq++) + '_' + Date.now();
        pending.set(reqId, { resolve, reject });
        window.AndroidBridge.dispatch(reqId, action, JSON.stringify(params || {}));
      });
    }
  };

  window.toEnglishDigits = function (val) {
    if (val === null || val === undefined) return '';
    return String(val)
      .replace(/[٠-٩]/g, d => String(d.charCodeAt(0) - 1632))
      .replace(/[۰-۹]/g, d => String(d.charCodeAt(0) - 1776))
      .replace(/٫/g, '.');
  };

  window.fmtNum = function (n) {
    const num = Number(n || 0);
    return Number.isFinite(num) ? num.toLocaleString('en-US', { maximumFractionDigits: 2 }) : '0';
  };

  window.escHtml = function (str) {
    return String(str || '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  };

  window.showToast = function (msg) {
    const box = document.getElementById('toastBox');
    box.textContent = msg;
    box.classList.add('show');
    clearTimeout(box._timer);
    box._timer = setTimeout(() => box.classList.remove('show'), 2800);
  };
})();
