/* Catalogue : filtres → commande TCP FILTER ; fiche → TCP GET ; réservation → RMI reserve(). */
(async function () {
  const { $, esc } = CL;
  const form = $("#filters");
  let cars = [];
  let timer = null;
  let seq = 0;

  // Pré-remplissage depuis l'URL (formulaire de l'accueil)
  $("#f-q").value = CL.param("q");
  $("#f-start").value = CL.param("start");
  $("#f-end").value = CL.param("end");
  $("#f-start").min = $("#f-end").min = CL.today();

  /** Construit la commande exactement comme la passerelle l'enverra au serveur TCP. */
  function buildCommand() {
    const clean = (v) => (v || "").replace(/\|/g, " ").trim();
    const start = $("#f-start").value, end = $("#f-end").value || (start ? start : "");
    return ["FILTER", clean($("#f-q").value), clean($("#f-brand").value), clean($("#f-min").value),
      clean($("#f-max").value), $("#f-av").checked ? "1" : "0", start, end].join("|");
  }

  function query() {
    const p = new URLSearchParams();
    ["q", "brand", "min", "max", "start", "end"].forEach((k) => {
      const v = form.elements[k].value.trim();
      if (v) p.set(k, v);
    });
    if ($("#f-av").checked) p.set("available", "1");
    return p.toString();
  }

  function onChange() {
    clearTimeout(timer);
    timer = setTimeout(load, 300);
  }

  async function load() {
    const my = ++seq;
    const j = await CL.api("/api/cars?" + query());
    if (my !== seq) return; // une recherche plus récente est en cours
    const grid = $("#grid");
    if (!j.ok) {
      $("#count").textContent = "Catalogue indisponible";
      grid.innerHTML = `<div class="empty" style="grid-column:1/-1"><h3>Le catalogue ne répond pas</h3><p>${esc(j.error)}</p></div>`;
      return;
    }
    const t = j.trace;
    cars = j.data;
    $("#count").textContent = cars.length + (cars.length > 1 ? " voitures trouvées" : " voiture trouvée");
    grid.innerHTML = cars.length
        ? cars.map(CL.carCard).join("")
        : `<div class="empty" style="grid-column:1/-1"><h3>Aucune voiture ne correspond</h3><p>Élargissez la fourchette de prix ou changez de période.</p></div>`;
  }

  form.addEventListener("input", onChange);
  form.addEventListener("reset", () => setTimeout(onChange, 0));
  form.addEventListener("submit", (e) => e.preventDefault());
  $("#grid").addEventListener("click", (e) => {
    const card = e.target.closest(".car-card");
    if (card) openCar(+card.dataset.id);
  });

  // ------------------------------------------------------------------
  // Fiche voiture (tiroir)
  // ------------------------------------------------------------------
  const drawer = $("#drawer"), overlay = $("#overlay");
  function close() {
    drawer.classList.remove("open");
    overlay.classList.remove("open");
    drawer.setAttribute("aria-hidden", "true");
  }
  $("#d-close").onclick = close;
  overlay.onclick = close;
  document.addEventListener("keydown", (e) => e.key === "Escape" && close());

  async function openCar(id) {
    drawer.classList.add("open");
    overlay.classList.add("open");
    drawer.setAttribute("aria-hidden", "false");
    $("#d-body").innerHTML = '<p class="muted">Envoi de la commande GET|' + id + "…</p>";
    const j = await CL.api("/api/car?id=" + id);
    if (!j.ok || !j.data) {
      $("#d-body").innerHTML = `<div class="alert alert-error">${esc(j.error || "Voiture introuvable.")}</div>`;
      return;
    }
    const c = j.data;
    $("#d-title").textContent = c.brand + " " + c.model;
    const start = $("#f-start").value || CL.addDays(CL.today(), 1);
    const end = $("#f-end").value || CL.addDays(start, 2);
    const u = CL.user;

    $("#d-body").innerHTML = `
      <div class="car-art" style="border-radius:12px">${CL.carArt(c)}</div>
      <section class="zone zone-tcp">
        <div class="zone-head"><h3>Fiche technique</h3><span class="via">${CL.chan("TCP")}<code>${esc(j.trace.request)}</code> · ${j.trace.durationMs} ms</span></div>
        <dl class="kv">
          <div><dt>Année</dt><dd>${c.year}</dd></div>
          <div><dt>Catégorie</dt><dd>${esc(c.category)}</dd></div>
          <div><dt>Boîte</dt><dd>${esc(c.transmission)}</dd></div>
          <div><dt>Carburant</dt><dd>${esc(c.fuel)}</dd></div>
          <div><dt>Places</dt><dd>${c.seats}</dd></div>
          <div><dt>Prix</dt><dd>${CL.price(c.pricePerDay)} / jour</dd></div>
        </dl>
        <p style="margin-top:14px">${esc(c.description)}</p>
        <details style="margin-top:12px"><summary class="small muted" style="cursor:pointer">Voir la ligne brute reçue du serveur</summary>
          <div style="margin-top:10px">${CL.frame(j.trace, { noPath: true })}</div></details>
      </section>
      <section class="zone zone-rmi">
        <div class="zone-head"><h3>Réserver</h3><span class="via">${CL.chan("RMI")}<code>reserve(token, ${c.id}, début, fin)</code></span></div>
        ${!c.active
        ? '<div class="alert alert-error">Cette voiture est désactivée par l\'administrateur : elle ne peut pas être réservée.</div>'
        : !u
            ? `<div class="alert alert-info">Connectez-vous pour réserver. La connexion est elle-même un appel RMI <code>login()</code>.</div>
             <p style="margin-top:12px" class="row"><a class="btn btn-primary" href="login.html?next=${encodeURIComponent("cars.html?car=" + c.id)}">Se connecter</a><a class="btn btn-light" href="register.html">Créer un compte</a></p>`
            : `<form id="book" class="stack">
               <div class="form-grid">
                 <label class="field"><span>Date de début</span><input class="input" type="date" name="start" value="${start}" min="${CL.today()}" required></label>
                 <label class="field"><span>Date de fin</span><input class="input" type="date" name="end" value="${end}" min="${CL.today()}" required></label>
               </div>
               <div class="total"><span id="b-days"></span><strong id="b-total"></strong></div>
               <button class="btn btn-rmi btn-block" type="submit">Réserver cette voiture</button>
               <div id="b-result"></div>
             </form>`}
      </section>`;

    const bf = $("#book");
    if (!bf) return;
    const recalc = () => {
      const s = bf.start.value, e = bf.end.value;
      if (!s || !e) return;
      const d = CL.daysBetween(s, e);
      $("#b-days").textContent = d > 0 ? d + (d > 1 ? " jours" : " jour") + " × " + CL.price(c.pricePerDay) : "Dates incohérentes";
      $("#b-total").textContent = d > 0 ? CL.price(d * c.pricePerDay) : "—";
    };
    bf.addEventListener("input", recalc);
    recalc();
    bf.addEventListener("submit", async (e) => {
      e.preventDefault();
      const btn = bf.querySelector("button");
      btn.disabled = true;
      btn.textContent = "Appel RMI en cours…";
      const r = await CL.api("/api/reservations", { carId: c.id, start: bf.start.value, end: bf.end.value });
      btn.disabled = false;
      btn.textContent = "Réserver cette voiture";
      const out = $("#b-result");
      if (r.ok) {
        const res = r.data;
        out.innerHTML = `<div class="alert alert-ok">Réservation #${res.id} confirmée : ${CL.date(res.start)} au ${CL.date(res.end)}, ${CL.price(res.totalPrice)}.
          <a href="reservations.html">Voir mes réservations</a></div>${CL.frame(r.trace, { noPath: true })}`;
        CL.toast("Réservation #" + res.id + " confirmée", "ok", r.trace);
        load();
      } else {
        out.innerHTML = `<div class="alert alert-error">${esc(r.error)}</div>${r.trace ? CL.frame(r.trace, { noPath: true }) : ""}`;
        CL.toast("Réservation refusée", "error", r.trace);
      }
    });
  }

  await CL.ready;
  // Liste des marques : commande TCP BRANDS
  const b = await CL.api("/api/brands");
  if (b.ok) {
    const sel = $("#f-brand");
    b.data.forEach((name) => sel.insertAdjacentHTML("beforeend", `<option>${esc(name)}</option>`));
    if (CL.param("brand")) sel.value = CL.param("brand");
  }
  await load();
  if (CL.param("car")) openCar(+CL.param("car"));
})();
