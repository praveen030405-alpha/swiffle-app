(function () {
  // A classic script still runs if an old WebView cannot parse the PDF.js module.
  var status = document.getElementById('status');
  function showRuntimeError() {
    if (status.dataset.stage !== 'boot') return;
    status.dataset.stage = 'runtime-error';
    status.textContent = 'The offline viewer could not start. Update Android System WebView or share the original.';
  }
  window.addEventListener('error', function (event) {
    if (event.target && event.target.tagName === 'SCRIPT') showRuntimeError();
  }, true);
  window.setTimeout(showRuntimeError, 20000);
}());
