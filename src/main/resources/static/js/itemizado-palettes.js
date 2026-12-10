(() => {
    const control = document.getElementById('itemizado-palette');
    if (!control) return;

    const key = 'certificaciones.itemizado.palette';
    const valid = new Set(['ocean', 'forest', 'plum', 'slate']);
    let saved = 'ocean';
    try {
        const stored = window.localStorage.getItem(key);
        if (valid.has(stored)) saved = stored;
    } catch (_) {
        // The default palette still works when browser storage is unavailable.
    }

    const apply = (palette) => {
        const selected = valid.has(palette) ? palette : 'ocean';
        document.body.dataset.itemizadoPalette = selected;
        control.value = selected;
    };

    apply(saved);
    control.addEventListener('change', () => {
        apply(control.value);
        try {
            window.localStorage.setItem(key, control.value);
        } catch (_) {
            // Keep the current selection for this page even without storage.
        }
    });
})();
