// Builds the phone tab bar from every .box[data-tab]; a tab toggles its panel.
(() => {
  const boxes = [...document.querySelectorAll('.box[data-tab]')];
  if (!boxes.length) return;
  document.body.classList.add('mob');
  const bar = document.createElement('nav'); bar.id = 'mtabs';
  for (const b of boxes) {
    const t = document.createElement('button'); t.textContent = b.dataset.tab;
    t.onclick = () => {
      const open = !b.classList.contains('aperta');
      boxes.forEach(x => x.classList.remove('aperta')); bar.querySelectorAll('button').forEach(x => x.classList.remove('on'));
      if (open) { b.classList.add('aperta'); t.classList.add('on'); }
    };
    bar.appendChild(t);
  }
  document.body.appendChild(bar);
})();
