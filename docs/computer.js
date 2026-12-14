const launcher = document.querySelector('.launcher');
const select = launcher.querySelector('select');
const commands = document.querySelectorAll('pre code');

launcher.hidden = false;
select.addEventListener('change', () => {
  for (const code of document.querySelectorAll("pre code, code[data-command]")) {
    code.textContent = code.textContent.replace(/^(python3?|py) /, select.value + ' ');
  }
});

if (navigator.clipboard?.writeText) {
  for (const code of commands) {
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = 'Copy';
    button.setAttribute('aria-live', 'polite');
    let reset;
    button.addEventListener('click', async () => {
      clearTimeout(reset);
      try {
        await navigator.clipboard.writeText(code.textContent);
        button.textContent = 'Copied';
      } catch {
        const selection = window.getSelection();
        selection.selectAllChildren(code);
        button.textContent = 'Copy manually';
      }
      reset = setTimeout(() => { button.textContent = 'Copy'; }, 2200);
    });
    code.after(button);
  }
}
