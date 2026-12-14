// The phone and lamp share the Android preset palette. No commands leave this page.
const art = document.querySelector('.art');
const demo = art.querySelector('.demo');
const palette = demo.querySelectorAll('button');
const phone = art.querySelector('.phone');
const phoneColors = phone.querySelectorAll('[data-preset], [data-saved]');

// Match Android's HSV readouts while retaining each preset's brightness.
function previewColor(name, hex) {
  const [r, g, b] = hex.match(/[\da-f]{2}/gi).map(pair => parseInt(pair, 16));
  const max = Math.max(r, g, b);
  const delta = max - Math.min(r, g, b);
  const sector = max === r ? (g - b) / delta
    : max === g ? 2 + (b - r) / delta : 4 + (r - g) / delta;
  const hue = delta ? (sector * 60 + 360) % 360 : 0;
  const saturation = max ? delta / max : 0;

  art.style.setProperty('--light', hex);
  phone.style.setProperty('--neutral', `rgb(${max} ${max} ${max})`);
  phone.style.setProperty('--pure', `hsl(${hue} 100% ${max / 255 * 50}%)`);
  phone.querySelector('#hue').textContent = Math.round(hue) + '°';
  phone.querySelector('#saturation').textContent = Math.round(saturation * 100) + '%';
  phone.querySelector('#hue-thumb').setAttribute('cx', 35 + 330 * hue / 360);
  phone.querySelector('#sat-thumb').setAttribute('cx', 35 + 330 * saturation);
  phone.querySelector('#preset').textContent = name;
  for (const field of phone.querySelectorAll('.hex')) field.textContent = hex;
  for (const item of phoneColors) {
    const selected = (item.dataset.preset || item.dataset.saved) === name;
    item.classList.toggle('selected', selected);
    item.setAttribute('aria-pressed', String(selected));
  }
  for (const button of palette) {
    button.setAttribute('aria-pressed', String(button.getAttribute('aria-label') === name));
  }
  demo.querySelector('output').textContent = `Try a color · ${name} · ${hex}`;
}

for (const button of palette) {
  const name = button.getAttribute('aria-label');
  const hex = phone.querySelector(`[data-preset="${name}"] circle`).getAttribute('fill').toUpperCase();
  button.style.setProperty('--color', hex);
  button.addEventListener('click', () => previewColor(name, hex));
  if (button.getAttribute('aria-pressed') === 'true') previewColor(name, hex);
}
for (const item of phoneColors) {
  const name = item.dataset.preset || item.dataset.saved;
  const hex = item.querySelector('circle').getAttribute('fill').toUpperCase();
  item.setAttribute('role', 'button');
  item.setAttribute('tabindex', '0');
  item.setAttribute('aria-label', item.dataset.saved ? 'Saved color ' + name : name);
  item.addEventListener('click', () => previewColor(name, hex));
  item.addEventListener('keydown', event => {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    if (!event.repeat) previewColor(name, hex);
  });
}
demo.hidden = false;

const viewer = document.querySelector('.viewer');
if (viewer.showModal) {
  const image = viewer.querySelector('img');
  for (const link of document.querySelectorAll('.gallery a')) {
    link.setAttribute('aria-haspopup', 'dialog');
    link.addEventListener('click', event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || event.button !== 0) return;
      event.preventDefault();
      image.alt = link.querySelector('img').alt;
      image.src = link.href;
      viewer.showModal();
    });
  }
  viewer.querySelector('button').addEventListener('click', () => viewer.close());
  viewer.addEventListener('click', event => {
    if (event.target === viewer) viewer.close();
  });
}

function openLinkedAnswer() {
  const target = document.getElementById(location.hash.slice(1));
  if (target instanceof HTMLDetailsElement) target.open = true;
}
window.addEventListener('hashchange', openLinkedAnswer);
openLinkedAnswer();
