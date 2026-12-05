/* Tableau de bord administrateur. */
(async function () {
  const { $, $$, esc } = CL;
  let cars = [];

  // ---------------- Onglets ----------------
  $$(".tab").forEach((t) => (t.onclick = () => {
    $$(".tab").forEach((x) => x.setAttribute("aria-selected", x === t));
    $$("[data-panel]").forEach((p) => p.classList.toggle("hidden", p.dataset.panel !== t.dataset.tab));
    if (t.dataset.tab === "res") loadReservations();
    if (t.dataset.tab === "users") loadUsers();
  }));

  // ---------------- Statistiques (RMI) ----------------
  async function loadStats() {
  }

  // ---------------- Parc (lecture TCP) ----------------
  async function loadCars() {
    const j = await CL.api("/api/cars");
    const t = $("#cars-table");
    if (!j.ok) {
      t.innerHTML = `<tr><td><div class="alert alert-error">${esc(j.error)}</div></td></tr>`;
      return null;
    }
    cars = j.data;
    t.innerHTML = `<thead><tr><th>Id</th><th>Voiture</th><th>Catégorie</th><th class="num">Prix / jour</th><th>Aujourd'hui</th><th>Statut</th><th></th></tr></thead>
      <tbody>${cars.map((c) => `<tr>
        <td class="muted">${c.id}</td>
        <td><span class="swatch" style="background:${esc(c.color)}"></span><strong>${esc(c.brand)} ${esc(c.model)}</strong> <span class="muted small">${c.year}</span></td>
        <td>${esc(c.category)} <span class="muted small">${esc(c.fuel)}</span></td>
        <td class="num">${CL.price(c.pricePerDay)}</td>
        <td>${c.availableToday ? '<span class="status status-ok">Libre</span>' : c.active ? '<span class="status status-mute">Louée</span>' : "—"}</td>
        <td>${c.active ? '<span class="status status-ok">Active</span>' : '<span class="status status-off">Désactivée</span>'}</td>
        <td class="num"><div class="row" style="justify-content:flex-end;gap:6px;flex-wrap:nowrap">
          <button class="btn btn-light btn-sm" data-edit="${c.id}">Modifier</button>
          <button class="btn ${c.active ? "btn-danger" : "btn-light"} btn-sm" data-toggle="${c.id}" data-active="${c.active ? 0 : 1}">${c.active ? "Désactiver" : "Activer"}</button>
        </div></td></tr>`).join("")}</tbody>`;
    return j;
  }

  /** Après une écriture RMI, relit par TCP et montre la preuve du partage des données. */
  async function proveShared(rmiTrace, carId, what) {
    const j = await loadCars();
    loadStats();
    if (!j) return;
    const c = cars.find((x) => x.id === carId);
    $("#shared-proof").innerHTML = `<div class="alert alert-ok" style="margin-bottom:16px">
      <strong>${esc(what)}</strong> par ${CL.chan("RMI")} <code>${esc(rmiTrace.operation)}()</code>, puis liste relue par ${CL.chan("TCP")} <code>LIST</code> :
      ${c ? `${esc(c.brand)} ${esc(c.model)} y figure ${c.active ? "active" : "désactivée"}, à ${CL.price(c.pricePerDay)} / jour.` : ""}</div>`;
  }

  $("#cars-table").addEventListener("click", async (e) => {
    const edit = e.target.closest("[data-edit]");
    const tog = e.target.closest("[data-toggle]");
    if (edit) openModal(cars.find((c) => c.id === +edit.dataset.edit));
    if (tog) {
      tog.disabled = true;
      const r = await CL.api("/api/admin/cars/active", { id: tog.dataset.toggle, active: tog.dataset.active });
      if (r.ok) {
        CL.toast((r.data.active ? "Voiture activée : " : "Voiture désactivée : ") + r.data.brand + " " + r.data.model, "ok", r.trace);
        proveShared(r.trace, r.data.id, r.data.active ? "Voiture activée" : "Voiture désactivée");
      } else {
        CL.toast(r.error, "error", r.trace);
        tog.disabled = false;
      }
    }
  });

  // ---------------- Formulaire voiture (RMI addCar / updateCar) ----------------
  const modal = $("#car-modal"), overlay = $("#overlay"), form = $("#car-form");
  function preview() {
    const d = Object.fromEntries(new FormData(form));
    $("#m-preview").innerHTML = CL.carArt({ brand: d.brand, model: d.model, category: d.category, color: d.color });
  }
  function openModal(car) {
    form.reset();
    $("#m-msg").innerHTML = "";
    form.year.max = new Date().getFullYear() + 1;
    if (car) {
      Object.entries(car).forEach(([k, v]) => form.elements[k] && (form.elements[k].value = v));
      $("#m-title").textContent = "Modifier " + car.brand + " " + car.model;
      $("#m-submit").textContent = "Enregistrer via RMI updateCar()";
    } else {
      form.id.value = "";
      form.year.value = new Date().getFullYear();
      $("#m-title").textContent = "Ajouter une voiture";
      $("#m-submit").textContent = "Enregistrer via RMI addCar()";
    }
    preview();
    modal.classList.add("open");
    overlay.classList.add("open");
    form.brand.focus();
  }
  function closeModal() {
    modal.classList.remove("open");
    overlay.classList.remove("open");
  }
  $("#add-car").onclick = () => openModal(null);
  $("#m-close").onclick = $("#m-cancel").onclick = overlay.onclick = closeModal;
  document.addEventListener("keydown", (e) => e.key === "Escape" && closeModal());
  form.addEventListener("input", preview);
  form.addEventListener("submit", async (e) => {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(form));
    const r = await CL.api("/api/admin/cars/save", data);
    if (!r.ok) {
      $("#m-msg").innerHTML = `<div class="alert alert-error">${esc(r.error)}</div>`;
      return;
    }
    closeModal();
    const what = data.id ? "Voiture modifiée" : "Voiture ajoutée";
    CL.toast(what + " : " + r.data.brand + " " + r.data.model, "ok", r.trace);
    proveShared(r.trace, r.data.id, what);
  });

  // ---------------- Réservations et clients (RMI) ----------------
  async function loadReservations() {
    const j = await CL.api("/api/admin/reservations");
    const t = $("#res-table");
    if (!j.ok) { t.innerHTML = `<tr><td>${esc(j.error)}</td></tr>`; return; }
    t.innerHTML = `<thead><tr><th>N°</th><th>Client</th><th>Voiture</th><th>Période</th><th class="num">Total</th><th>Statut</th><th></th></tr></thead>
      <tbody>${j.data.map((r) => `<tr>
        <td class="muted">#${r.id}</td>
        <td><strong>${esc(r.userName)}</strong><br><span class="small muted">${esc(r.userEmail)}</span></td>
        <td>${esc(r.carLabel)}</td>
        <td>${CL.date(r.start)} au ${CL.date(r.end)}<br><span class="small muted">${r.days} jour(s)</span></td>
        <td class="num">${CL.price(r.totalPrice)}</td>
        <td>${r.status === "CONFIRMEE" ? '<span class="status status-ok">Confirmée</span>' : '<span class="status status-off">Annulée</span>'}</td>
        <td class="num">${r.status === "CONFIRMEE" ? `<button class="btn btn-danger btn-sm" data-cancel="${r.id}">Annuler</button>` : ""}</td>
      </tr>`).join("") || '<tr><td colspan="7" class="muted">Aucune réservation.</td></tr>'}</tbody>`;
  }
  $("#res-table").addEventListener("click", async (e) => {
    const b = e.target.closest("[data-cancel]");
    if (!b) return;
    if (!b.dataset.armed) {
      b.dataset.armed = "1";
      b.textContent = "Confirmer";
      setTimeout(() => { if (b.isConnected) { delete b.dataset.armed; b.textContent = "Annuler"; } }, 4000);
      return;
    }
    const r = await CL.api("/api/reservations/cancel", { id: b.dataset.cancel });
    CL.toast(r.ok ? "Réservation #" + r.data.id + " annulée" : r.error, r.ok ? "ok" : "error", r.trace);
    loadReservations();
    loadStats();
  });

  async function loadUsers() {
    const j = await CL.api("/api/admin/users");
    const t = $("#users-table");
    if (!j.ok) { t.innerHTML = `<tr><td>${esc(j.error)}</td></tr>`; return; }
    t.innerHTML = `<thead><tr><th>Id</th><th>Nom</th><th>E-mail</th><th>Téléphone</th><th>Rôle</th><th class="num">Réservations</th></tr></thead>
      <tbody>${j.data.map((u) => `<tr><td class="muted">${u.id}</td><td><strong>${esc(u.fullName)}</strong></td><td>${esc(u.email)}</td>
        <td>${esc(u.phone || "—")}</td><td>${u.role === "ADMIN" ? '<span class="chan chan-rmi">Administrateur</span>' : "Client"}</td>
        <td class="num">${u.reservationCount}</td></tr>`).join("")}</tbody>`;
  }

  // ---------------- Démarrage ----------------
  const user = await CL.ready;
  if (!user) { location.href = "login.html?next=admin.html"; return; }
  if (user.role !== "ADMIN") {
    // Un client ne voit pas la page ; on montre aussi le refus côté serveur RMI.
    const r = await CL.api("/api/admin/stats", null, { redirectOnAuth: false });
    document.querySelector("main").innerHTML = `<div class="page-head"><h1 style="font-size:2rem">Accès réservé à l'administrateur</h1>
      <p class="lead">Votre compte est un compte client. Le serveur RMI a refusé l'appel :</p></div>
      <div style="max-width:760px">${r.trace ? CL.frame(r.trace) : ""}</div>
      <p style="margin-top:20px"><a class="btn btn-primary" href="cars.html">Retour au catalogue</a></p>`;
    return;
  }
  loadStats();
  loadCars();
})();
