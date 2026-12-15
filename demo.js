const $ = selector => document.querySelector(selector);
const orb = '<div class="orb"><svg viewBox="0 0 36 36" aria-hidden="true"><use href="#sound"/></svg></div>';
const bot = '<div class="bot">'+orb+'Echo <span>Asystent AI</span></div>';
const score = '<div class="score">Twoja ocena · 4/5</div>';

for (let i=0; i<56; i++) {
  const x = i/55;
  const line = document.createElementNS('http://www.w3.org/2000/svg','path');
  line.setAttribute('d',`M-8 ${683+180*x} C300 ${910-170*x} 520 ${928+120*x} 797 ${625+70*x} S1210 ${84+550*x} 1450 ${326+245*x}`);
  line.setAttribute('opacity',0.14+0.22*x);
  $('#waves').append(line);
}

const colors = ['#ff8186','#ffab72','#ffda65','#83dfb2','#46d4c6'];
const mouths = ['M14 34Q24 21 34 34','M15 32Q24 26 33 32','M16 31H32','M14 28Q24 40 34 28','M13 27Q24 44 35 27Z'];
function rating(selected) {
  const faces = colors.map((color,i)=>`
    <div class="face ${selected && i===3?'chosen':''}">
      <svg viewBox="0 0 48 48" fill="#102448" aria-hidden="true">
        <circle cx="24" cy="24" r="23" fill="${color}"/>
        <ellipse cx="16" cy="19" rx="2" ry="2.8"/><ellipse cx="32" cy="19" rx="2" ry="2.8"/>
        <path d="${mouths[i]}" stroke="#102448" stroke-width="2.6" stroke-linecap="round" fill="${i===4?'#102448':'none'}"/>
      </svg>${i+1}
    </div>`).join('');
  return orb+'<h2>Jak oceniasz pracę<br>z narzędziem <em>Shopper</em>?</h2><div class="faces">'+faces+'</div><div class="legend"><span>Bardzo źle</span><span>Świetnie</span></div>';
}

const reply = text => bot+'<div class="bubble">'+text+'</div>';
const mine = text => '<div class="bubble mine">'+text+'</div>';
const opening = score+reply('Dzięki za ocenę! 🙂 Co najbardziej przydałoby Ci się w aplikacji Shopper?');
const choice = 'Zapisywanie filtrów';
const followup = mine(choice)+reply('Świetna sugestia! ⚡ Kiedy najczęściej ustawiasz te same filtry?');
const answer = 'Codziennie rano szukam klientów z Warszawy bez kontaktu od 30 dni.';
const last = mine(answer)+reply('Co dałoby Ci zapisanie takiego widoku?');
const benefit = 'Jedno kliknięcie zamiast trzech filtrów. Muszę już wracać do pracy.';
const reduced = matchMedia('(prefers-reduced-motion: reduce)');
function draft(text, fraction) {
  const count = reduced.matches ? text.length : Math.ceil(text.length*Math.min(1,fraction));
  const typing = count < text.length ? ' typing' : '';
  return `<div class="draft${typing}">${text.slice(0,count)}</div>`;
}

// Each scene is a function of elapsed time so seeking works in either direction.
const start = rating(false);
const picked = rating(true);
function scene(t) {
  if (t<1.6) return start;
  if (t<2.6) return picked;
  if (t<3.3) return score+reply('…');
  if (t<8) return opening+`<div class="options"><span class="${t>=7.2?'selected':''}">${choice}</span><span>Szybszy import</span><span>Lepsze raporty</span></div>`;
  if (t<9) return opening+mine(choice);
  if (t<12) return followup;
  if (t<16) return followup+draft(answer,(t-12)/3.2);
  if (t<17.5) return followup+mine(answer);
  if (t<20) return last;
  if (t<24) return last+draft(benefit,(t-20)/3.2);
  if (t<27) return mine(benefit)+reply('Jasne, kończymy. Dzięki za przykład z poranną listą klientów!');
  return orb+'<h2>Dziękujemy za opinię!</h2><p>Ocena 4/5 i rozmowa zostały zapisane.</p>';
}

const slider = $('input');
const lengthSec = Number(slider.max);
let elapsed = 0;
let since = 0;
let frame = null;
let previous = '';
const clock = seconds => '0:'+String(Math.floor(seconds)).padStart(2,'0');
function render() {
  const content = scene(elapsed);
  if (previous!==content) {
    $('#scene').innerHTML = content;
    previous = content;
  }
  slider.value = elapsed;
  slider.style.setProperty('--progress',elapsed/lengthSec*100+'%');
  $('time').textContent = clock(elapsed)+' / '+clock(lengthSec);
  slider.setAttribute('aria-valuetext', Math.floor(elapsed)+' s z 30 s');
}
function controls() {
  const label = frame!==null?'Pauza':elapsed===lengthSec?'Odtwórz ponownie':elapsed?'Wznów demo':'Odtwórz demo';
  $('#play span').textContent = label;
  $('#toggle').setAttribute('aria-label',label);
  $('#icon').setAttribute('d',frame!==null?'M5 4h5v16H5zM14 4h5v16h-5z':'M6 3L21 12L6 21Z');
}
function stop() {
  cancelAnimationFrame(frame);
  frame = null;
  controls();
}
function tick(now) {
  elapsed = Math.min(lengthSec, Math.max(0,(now-since)/1000));
  render();
  if (elapsed===lengthSec) stop();
  else frame = requestAnimationFrame(tick);
}
function toggle() {
  if (frame!==null) return stop();
  if (elapsed===lengthSec) elapsed = 0;
  since = performance.now()-elapsed*1000;
  frame = requestAnimationFrame(tick);
  controls();
  $('.player').scrollIntoView({block:'nearest',behavior:reduced.matches?'instant':'smooth'});
}
$('#play').onclick = $('#toggle').onclick = toggle;
$('#reset').onclick = () => {
  elapsed = 0;
  since = performance.now();
  render();
  controls();
};
slider.oninput = () => {
  elapsed = Number(slider.value);
  since = performance.now()-elapsed*1000;
  render();
  controls();
};
$('#info').onclick = () => {
  stop();
  $('dialog').showModal();
};
document.addEventListener('visibilitychange',()=>{ if (document.hidden) stop(); });
render();
controls();
