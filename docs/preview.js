// The phone and lamp share the Android preset palette. No commands leave this page.
const art = document.querySelector('.art');
const demo = art.querySelector('.demo');
const palette = demo.querySelectorAll('button');
const phone = art.querySelector('.phone');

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
  for (const item of phone.querySelectorAll('[data-preset], [data-saved]')) {
    item.classList.toggle('selected', (item.dataset.preset || item.dataset.saved) === name);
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
for (const item of phone.querySelectorAll('[data-preset], [data-saved]')) {
  const name = item.dataset.preset || item.dataset.saved;
  const hex = item.querySelector('circle').getAttribute('fill').toUpperCase();
  item.addEventListener('click', () => previewColor(name, hex));
}
demo.hidden = false;

function openLinkedAnswer() {
  const target = document.getElementById(location.hash.slice(1));
  if (target instanceof HTMLDetailsElement) target.open = true;
}
window.addEventListener('hashchange', openLinkedAnswer);
openLinkedAnswer();
