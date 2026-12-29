(() => {
  const forms = [...document.querySelectorAll('form[data-unsaved-guard]')];
  if (!forms.length) return;

  const snapshot = form => JSON.stringify([...form.elements]
    .filter(field => field.name && !field.disabled && !['hidden', 'submit', 'button', 'reset'].includes(field.type))
    .map(field => [field.name, field.type === 'checkbox' || field.type === 'radio' ? field.checked : field.value]));
  const initial = new Map(forms.map(form => [form, snapshot(form)]));
  const failed = new Set(forms.filter(form => form.dataset.unsavedError === 'true'));
  const dirty = () => forms.some(form => failed.has(form) || snapshot(form) !== initial.get(form));
  let leaving = false;

  const allowLeave = event => {
    if (!dirty()) return true;
    if (!window.confirm('内容尚未保存，是否放弃修改并离开？')) {
      event.preventDefault();
      return false;
    }
    leaving = true;
    return true;
  };
  document.addEventListener('click', event => {
    const link = event.target.closest('a[href]');
    if (!link || event.defaultPrevented || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey
        || link.hasAttribute('download') || (link.target && link.target !== '_self')) return;
    const destination = new URL(link.href, location.href);
    if (destination.origin === location.origin && destination.pathname === location.pathname
        && destination.search === location.search && destination.hash) return;
    allowLeave(event);
  });
  document.addEventListener('submit', event => {
    if (event.defaultPrevented) return;
    if (forms.includes(event.target)) leaving = true;
    else allowLeave(event); // Includes POST logout without changing its CSRF protection.
  });
  for (const form of forms) form.addEventListener('reset', () => failed.delete(form));
  window.addEventListener('beforeunload', event => {
    if (leaving || !dirty()) return;
    event.preventDefault();
    event.returnValue = '';
  });
  window.addEventListener('pageshow', () => { leaving = false; });
})();
