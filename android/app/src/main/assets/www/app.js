(async () => {
  try {
    if (!('DecompressionStream' in window)) throw new Error('This browser does not support compressed app assets.');
    const response = await fetch('./app.bundle.gz');
    if (!response.ok) throw new Error('Could not load the Aurora music engine.');
    const source = await new Response(response.body.pipeThrough(new DecompressionStream('gzip'))).text();
    const script = document.createElement('script');
    script.textContent = source;
    document.body.appendChild(script);
  } catch (error) {
    console.error('Aurora music engine failed to load:', error);
    const notice = document.createElement('p');
    notice.textContent = 'Aurora could not start. Please reload this page in an up-to-date browser.';
    notice.style.cssText = 'position:fixed;inset:auto 16px 110px;padding:14px;background:#312033;color:white;border-radius:12px;z-index:99;text-align:center';
    document.body.appendChild(notice);
  }
})();