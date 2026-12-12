// This demo changes only the illustration. It never connects to the lights.
const demo = document.querySelector('.demo');
const palette = demo.querySelectorAll('button');
demo.hidden = false;
for (const swatch of palette) {
  swatch.addEventListener('click', () => {
    for (const other of palette) other.setAttribute('aria-pressed', String(other === swatch));
    document.querySelector('.art').style.setProperty('--light', swatch.style.getPropertyValue('--color'));
    demo.querySelector('output').textContent = 'Try a color · ' + swatch.getAttribute('aria-label');
  });
}

function openLinkedAnswer() {
  const target = document.getElementById(location.hash.slice(1));
  if (target instanceof HTMLDetailsElement) target.open = true;
}
window.addEventListener('hashchange', openLinkedAnswer);
openLinkedAnswer();
