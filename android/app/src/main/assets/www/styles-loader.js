(async () => {
  try {
    if (!('DecompressionStream' in window)) throw new Error('This browser does not support compressed app assets.');
    const response = await fetch('./styles.bundle.gz');
    if (!response.ok) throw new Error('Could not load Aurora styles.');
    const css = await new Response(response.body.pipeThrough(new DecompressionStream('gzip'))).text();
    const style = document.createElement('style');
    style.id = 'aurora-base-styles';
    style.textContent = css;
    document.head.appendChild(style);
    const glass = document.createElement('link');
    glass.rel = 'stylesheet';
    glass.href = './liquid-glass.css';
    document.head.appendChild(glass);
  } catch (error) {
    console.error('Aurora styles failed to load:', error);
  }
})();