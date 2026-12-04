    // ===================================================================
    // DIALOG SETTINGS · ITEM CELLS · INTERACTIVE BUTTONS  (additions)
    // ===================================================================
    const ACTION_TYPES = ['none', 'callback', 'command', 'url', 'goto'];
    const DIALOG_ID_RE = /^[a-z0-9_.-]+:[a-z0-9/._-]+$/;
    const DIALOG_TYPES = ['notice', 'confirmation', 'multiAction', 'serverLinks'];
    const AFTER_ACTIONS = ['CLOSE', 'NONE', 'WAIT_FOR_RESPONSE'];
    const INPUT_TYPES = ['text', 'boolean', 'single', 'range'];
    const ITEM_ID_RE = /^[a-z0-9_.-]+:[a-z0-9/._-]+$/;
    const HEX6 = /^#[0-9a-f]{6}$/i;
    const DARK_GRAY = '#555555';
    const clone = value => JSON.parse(JSON.stringify(value));
    const asStr = (v, d = '', max = 2000) => typeof v === 'string' ? v.slice(0, max) : d;
    const asBool = (v, d) => typeof v === 'boolean' ? v : d;
    const asPick = (v, list, d) => list.includes(v) ? v : d;
    const asHex = (v, d) => typeof v === 'string' && HEX6.test(v) ? v.toLowerCase() : d;
    const asNum = (v, min, max, d) => v !== '' && v !== null && v !== undefined && Number.isFinite(Number(v)) ? Math.max(min, Math.min(max, Number(v))) : d;
    const slug = s => String(s || '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '') || 'action';
    const normItemId = s => {
        s = String(s || '').trim().toLowerCase().replace(/\s+/g, '_');
        if (!s) return '';
        if (!s.includes(':')) s = 'minecraft:' + s;
        return ITEM_ID_RE.test(s) ? s : '';
    };
    const itemShort = id => String(id).replace(/^[^:]*:/, '');
    const prettyItem = id => itemShort(id).split(/[_/]/).filter(Boolean).map(w => w[0].toUpperCase() + w.slice(1)).join(' ');

