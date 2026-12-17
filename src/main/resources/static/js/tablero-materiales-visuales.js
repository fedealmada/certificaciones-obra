(() => {
  const root = document.querySelector('#cg-material-map');
  const canvas = document.querySelector('#cg-map-canvas');
  const svg = document.querySelector('#cg-map-wires');
  if (!root || !canvas || !svg) return;
  const group = svg.querySelector('g');
  const ns = 'http://www.w3.org/2000/svg';
  const message = document.querySelector('#cg-map-message');
  const actions = document.querySelector('#cg-map-actions');
  const saveButton = document.querySelector('#cg-map-save');
  const cancelButton = document.querySelector('#cg-map-cancel');
  const pendingCount = document.querySelector('#cg-map-pending-count');
  const keyOf = link => `${link.materialId}:${link.taskId}`;
  const baseline = [...document.querySelectorAll('#cg-map-existing-links > span')].map(node => ({
    materialId: node.dataset.materialId,
    taskId: node.dataset.taskId,
    importe: node.dataset.importe
  }));
  let links = baseline.map(link => ({ ...link }));
  let drag = null;
  let preview = null;
  let saving = false;

  const byId = (selector, attribute, id) => [...canvas.querySelectorAll(selector)].find(node => node.dataset[attribute] === String(id));
  const port = (selector, attribute, id) => byId(selector, attribute, id)?.querySelector('.cg-map-port');
  const point = element => {
    const bounds = element.getBoundingClientRect();
    const area = canvas.getBoundingClientRect();
    return { x: bounds.left + bounds.width / 2 - area.left, y: bounds.top + bounds.height / 2 - area.top };
  };
  const pathFor = (from, to) => {
    const bend = Math.max(45, Math.abs(to.x - from.x) * .42);
    return `M ${from.x} ${from.y} C ${from.x + bend} ${from.y}, ${to.x - bend} ${to.y}, ${to.x} ${to.y}`;
  };
  const changes = () => {
    const before = new Map(baseline.map(link => [keyOf(link), link]));
    const after = new Map(links.map(link => [keyOf(link), link]));
    const payload = (accion, link) => ({
      accion,
      materialId: Number(link.materialId),
      tareaId: Number(link.taskId),
      importe: Number(link.importe)
    });
    return [
      ...[...before].filter(([key]) => !after.has(key)).map(([, link]) => payload('desconectar', link)),
      ...[...after].filter(([key]) => !before.has(key)).map(([, link]) => payload('conectar', link))
    ];
  };
  const showMessage = (text, kind = 'warning') => {
    message.hidden = !text;
    message.textContent = text;
    message.className = `alert alert-${kind}`;
    message.setAttribute('role', kind === 'danger' ? 'alert' : 'status');
  };
  const render = () => {
    const bounds = canvas.getBoundingClientRect();
    svg.setAttribute('viewBox', `0 0 ${Math.max(1, bounds.width)} ${Math.max(1, bounds.height)}`);
    group.replaceChildren();
    const savedKeys = new Set(baseline.map(keyOf));
    for (const link of links) {
      const materialPort = port('[data-material-id]', 'materialId', link.materialId);
      const taskPort = port('[data-task-id]', 'taskId', link.taskId);
      if (!materialPort || !taskPort) continue;
      const path = document.createElementNS(ns, 'path');
      path.setAttribute('d', pathFor(point(materialPort), point(taskPort)));
      const task = byId('[data-task-id]', 'taskId', link.taskId);
      const locked = Number(task?.dataset.avanceAcumulado || 0) > 0;
      path.setAttribute('class', `is-link ${savedKeys.has(keyOf(link)) ? 'is-saved' : 'is-pending'}${locked ? ' is-locked' : ''}`);
      path.dataset.materialId = link.materialId;
      path.dataset.taskId = link.taskId;
      path.setAttribute('aria-label', `${savedKeys.has(keyOf(link)) ? 'Conexión guardada' : 'Conexión pendiente'}; arrastrar fuera de una tarjeta para desconectar`);
      group.append(path);
    }
    const assignedByTask = new Map();
    for (const link of links) assignedByTask.set(link.taskId, (assignedByTask.get(link.taskId) || 0) + Number(link.importe));
    for (const node of canvas.querySelectorAll('[data-task-id]')) {
      const assigned = node.querySelector('.cg-map-assigned');
      if (!assigned) continue;
      const amount = assignedByTask.get(node.dataset.taskId) || 0;
      assigned.dataset.assignedTotal = String(amount);
      assigned.textContent = `Materiales asignados: $ ${amount.toLocaleString('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
    }
    if (preview) {
      const path = document.createElementNS(ns, 'path');
      path.setAttribute('d', preview());
      path.setAttribute('class', 'is-preview');
      group.append(path);
    }
    const pending = changes().length;
    actions.hidden = pending === 0 || root.dataset.bloqueado === 'true';
    pendingCount.textContent = `${pending} cambio${pending === 1 ? '' : 's'} pendiente${pending === 1 ? '' : 's'}`;
    saveButton.disabled = saving || pending === 0;
    cancelButton.disabled = saving;
  };
  const setDraftConnection = async (state, target) => {
    const task = target?.closest('[data-task-id]');
    if (!task || task.dataset.bloqueada === 'true' || root.dataset.bloqueado === 'true') return;
    if (links.some(link => link.materialId === String(state.materialId) && link.taskId === task.dataset.taskId)) {
      showMessage('Ese material ya está conectado con esta tarea.');
      return;
    }
    const material = byId('[data-material-id]', 'materialId', state.materialId);
    const amountOnBoard = links.filter(link => link.materialId === String(state.materialId)).reduce((sum, link) => sum + Number(link.importe), 0);
    const available = Number(material?.dataset.disponible || 0) + amountOnBoard;
    if (available <= 0) return;
    const formatted = available.toLocaleString('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    const importe = window.prompt(`Importe a asignar a “${material.dataset.materialNombre}” (disponible $ ${formatted})`, formatted);
    if (importe === null) return;
    const raw = importe.trim();
    const normalized = raw.includes(',') ? raw.replaceAll('.', '').replace(',', '.') : (/^\d{1,3}(\.\d{3})+$/.test(raw) ? raw.replaceAll('.', '') : raw);
    const parsed = Number(normalized);
    if (!Number.isFinite(parsed) || parsed <= 0 || parsed > available) throw new Error('Ingresá un importe positivo que no supere el disponible.');
    links.push({ materialId: String(state.materialId), taskId: task.dataset.taskId, importe: parsed.toFixed(2) });
    showMessage('Conexión agregada al borrador. Guardá los cambios para aplicarla.', 'info');
  };
  const finish = async event => {
    if (!drag) return;
    const state = drag;
    drag = null;
    preview = null;
    render();
    const target = document.elementFromPoint(event.clientX, event.clientY);
    try {
      if (state.type === 'connect') {
        await setDraftConnection(state, target);
      } else if (state.type === 'disconnect' && state.moved && !target?.closest('.cg-map-node')) {
        links = links.filter(link => !(link.materialId === state.materialId && link.taskId === state.taskId));
        showMessage('Cable quitado del borrador. Guardá los cambios para aplicar la desconexión.', 'info');
      }
    } catch (error) {
      showMessage(error.message, 'danger');
    }
    render();
  };
  const postChanges = async () => {
    const pending = changes();
    if (!pending.length || saving) return;
    saving = true;
    render();
    try {
      const response = await fetch(root.dataset.guardarUrl, {
        method: 'POST', credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
        body: JSON.stringify(pending)
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || 'No se pudieron guardar los cambios.');
      showMessage('Cambios guardados correctamente.', 'success');
      window.location.reload();
    } catch (error) {
      saving = false;
      render();
      showMessage(error.message, 'danger');
    }
  };
  saveButton.addEventListener('click', postChanges);
  cancelButton.addEventListener('click', () => {
    links = baseline.map(link => ({ ...link }));
    showMessage('Se descartaron los cambios pendientes.', 'secondary');
    render();
  });
  canvas.addEventListener('pointerdown', event => {
    const materialPort = event.target.closest('.is-material-port:not(:disabled)');
    if (materialPort && root.dataset.bloqueado === 'false') {
      const material = materialPort.closest('[data-material-id]');
      if (!material) return;
      event.preventDefault();
      drag = { type: 'connect', materialId: material.dataset.materialId, start: point(materialPort) };
      preview = () => pathFor(drag.start, { x: drag.x || drag.start.x, y: drag.y || drag.start.y });
      render();
      return;
    }
    const cable = event.target.closest('path.is-link');
    if (!cable || root.dataset.bloqueado !== 'false') return;
    event.preventDefault();
    const link = links.find(item => item.materialId === cable.dataset.materialId && item.taskId === cable.dataset.taskId);
    const task = byId('[data-task-id]', 'taskId', link?.taskId);
    if (!link || !task || task.dataset.bloqueada === 'true') return;
    if (Number(task.dataset.avanceAcumulado || 0) > 0) {
      showMessage('Solo se pueden desconectar cables de tareas con 0 % de avance acumulado.');
      return;
    }
    const taskPort = port('[data-task-id]', 'taskId', link.taskId);
    if (!taskPort) return;
    drag = { type: 'disconnect', materialId: link.materialId, taskId: link.taskId, fixed: point(taskPort), startX: event.clientX, startY: event.clientY, moved: false };
    preview = () => pathFor({ x: drag.x || drag.fixed.x, y: drag.y || drag.fixed.y }, drag.fixed);
  });
  window.addEventListener('pointermove', event => {
    if (!drag) return;
    const area = canvas.getBoundingClientRect();
    drag.x = event.clientX - area.left;
    drag.y = event.clientY - area.top;
    if (drag.type === 'disconnect' && Math.hypot(event.clientX - drag.startX, event.clientY - drag.startY) > 8) drag.moved = true;
    render();
  });
  window.addEventListener('pointerup', finish);
  window.addEventListener('pointercancel', () => { drag = null; preview = null; render(); });
  window.addEventListener('resize', render);
  window.addEventListener('beforeunload', event => {
    if (changes().length) { event.preventDefault(); event.returnValue = ''; }
  });
  if ('ResizeObserver' in window) new ResizeObserver(render).observe(canvas);
  render();
})();
