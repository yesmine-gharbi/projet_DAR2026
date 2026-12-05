
(function () {
  "use strict";

  const CL = (window.CL = {});
  CL.user = null;

  // ------------------------------------------------------------------
  // Outils
  // ------------------------------------------------------------------
  CL.esc = (v) =>
    String(v == null ? "" : v).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

  CL.$ = (sel, root) => (root || document).querySelector(sel);
  CL.$$ = (sel, root) => Array.from((root || document).querySelectorAll(sel));

  const priceFmt = new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 0 });
  CL.price = (n) => priceFmt.format(n) + " TND";
  CL.date = (iso) => new Date(iso + "T00:00:00").toLocaleDateString("fr-FR", { day: "numeric", month: "short", year: "numeric" });
  CL.dateShort = (iso) => new Date(iso + "T00:00:00").toLocaleDateString("fr-FR", { weekday: "short", day: "numeric", month: "short" });
  CL.iso = (d) => {
    const z = new Date(d.getTime() - d.getTimezoneOffset() * 60000);
    return z.toISOString().slice(0, 10);
  };
  CL.today = () => CL.iso(new Date());
  CL.addDays = (iso, n) => {
    const d = new Date(iso + "T00:00:00");
    d.setDate(d.getDate() + n);
    return CL.iso(d);
  };
  CL.daysBetween = (a, b) => Math.round((new Date(b + "T00:00:00") - new Date(a + "T00:00:00")) / 86400000) + 1;
  CL.param = (name) => new URLSearchParams(location.search).get(name) || "";

  CL.chan = (ch) => `<span class="chan chan-${ch.toLowerCase()}">${ch}</span>`;

  // ------------------------------------------------------------------
  // Appels à la passerelle web
  // ------------------------------------------------------------------
  /**
   * Appelle l'API. Chaque réponse contient éventuellement "trace" : la description
   * de l'échange TCP ou RMI que la passerelle a réalisé. On l'affiche dans le dock.
   */
  CL.api = async function (path, data, opts) {
    opts = opts || {};
    const init = { headers: {} };
    if (data) {
      init.method = "POST";
      init.headers["Content-Type"] = "application/x-www-form-urlencoded";
      init.body = new URLSearchParams(data);
    }
    let json;
    try {
      const res = await fetch(path, init);
      json = await res.json();
    } catch (e) {
      json = { ok: false, error: "Le serveur web CarLink ne répond pas. Vérifiez que CarLinkWebServer est démarré." };
    }
    if (json.needLogin && opts.redirectOnAuth !== false) {
      location.href = "login.html?next=" + encodeURIComponent(location.pathname.slice(1) + location.search);
    }
    return json;
  };

  // ------------------------------------------------------------------
  // Messages (toasts)
  // ------------------------------------------------------------------
  CL.toast = function (message, type, trace) {
    let box = CL.$(".toasts");
    if (!box) {
      box = document.createElement("div");
      box.className = "toasts";
      box.setAttribute("aria-live", "polite");
      document.body.appendChild(box);
    }
    const t = document.createElement("div");
    t.className = "toast" + (type === "error" ? " error" : "");
    const meta = trace
      ? `<div class="t-meta">${CL.chan(trace.channel)}<span>${CL.esc(trace.operation)}${trace.channel === "RMI" ? "()" : ""}</span><span>${trace.durationMs} ms</span></div>`
      : "";
    t.innerHTML = `<div><b>${CL.esc(message)}</b>${meta}</div>`;
    box.appendChild(t);
    setTimeout(() => t.remove(), type === "error" ? 6500 : 4200);
  };

  // ------------------------------------------------------------------
  // Rendu d'une trame (échange TCP ou RMI)
  // ------------------------------------------------------------------
  CL.frame = function (t, opts) {
    opts = opts || {};
    const ch = t.channel.toLowerCase();
    const isTcp = t.channel === "TCP";
    const target = isTcp ? "Serveur TCP " + t.target : "Objet distant " + t.target.split("/")[0];
    const sentLabel = isTcp ? "Envoyé" : "Appel";
    const recvLabel = isTcp ? "Reçu" : "Retour";
    const recv = (t.response || [])
      .map((l, i) => {
        const e = CL.esc(l);
        if (isTcp && (i === 0 || l === "END")) return `<span class="${l.startsWith("ERR") ? "e" : "h"}">${e}</span>`;
        if (l.startsWith("throws")) return `<span class="e">${e}</span>`;
        return e;
      })
      .join("\n");
    const details = Object.entries(t.details || {})
      .map(([k, v]) => `<span>${CL.esc(k)} : <b>${CL.esc(v)}</b></span>`)
      .join("");
    return `<div class="frame ${ch}${t.ok ? "" : " fail"}">
      <div class="frame-head">${CL.chan(t.channel)}<span class="op">${CL.esc(t.operation)}${isTcp ? "" : "()"}</span>
        <span class="small muted">${CL.esc(t.httpPath || "")}</span><span class="t">${CL.esc(t.time)} · ${t.durationMs} ms</span></div>
      ${opts.noPath ? "" : `<div class="path"><span class="hop">Navigateur</span><span class="arrow a-http">HTTP</span><span class="hop">Passerelle :8080</span><span class="arrow a-${ch}">${t.channel}</span><span class="hop">${CL.esc(target)}</span></div>`}
      <div class="io"><div class="side">${sentLabel}</div><pre>${CL.esc(t.request)}</pre></div>
      <div class="io"><div class="side">${recvLabel}</div><pre>${recv}</pre></div>
      ${details ? `<div class="frame-details">${details}</div>` : ""}
    </div>`;
  };

  // ------------------------------------------------------------------
  // Dock réseau + inspecteur
  // ------------------------------------------------------------------
  CL.dock = {
    lastSeq: 0,
    counts: { tcp: 0, rmi: 0 },
    timer: null,
    init() {
      const dock = document.createElement("div");
      dock.className = "net-dock";
      dock.innerHTML = `
        <span class="dock-title">Réseau</span>
        <div class="dock-counts"><span class="chan chan-tcp" id="dock-tcp">TCP 0</span><span class="chan chan-rmi" id="dock-rmi">RMI 0</span></div>
        <div class="dock-last" id="dock-last"><span class="muted small">Les échanges TCP et RMI de la passerelle s'afficheront ici.</span></div>
        <button class="btn btn-ghost" id="dock-open" aria-expanded="false" aria-controls="inspector">Voir les échanges</button>`;
      document.body.appendChild(dock);

      const insp = document.createElement("aside");
      insp.className = "inspector";
      insp.id = "inspector";
      insp.setAttribute("aria-label", "Inspecteur réseau");
      insp.innerHTML = `
        <div class="drawer-head"><div><h3>Inspecteur réseau</h3><p class="small muted">Toutes les requêtes TCP et RMI faites par la passerelle, en direct.</p></div>
        <button class="icon-btn" id="insp-close" aria-label="Fermer">✕</button></div>
        <div class="legend">${CL.chan("TCP")} trame texte sur socket, port 5000 ${CL.chan("RMI")} appel de méthode Java, port 1099
          <a href="architecture.html" class="small" style="margin-left:auto">Vue architecture</a></div>
        <div class="drawer-body" id="insp-list"><p class="muted">Aucun échange pour l'instant.</p></div>`;
      document.body.appendChild(insp);

      CL.$("#dock-open").onclick = () => this.toggle();
      CL.$("#insp-close").onclick = () => this.toggle(false);
      // Récupère le dernier échange (utile après un changement de page)
      CL.api("/api/monitor?after=0").then((j) => {
        if (!j.ok) return;
        const entries = j.data.entries;
        this.counts = { tcp: j.data.counters.tcp, rmi: j.data.counters.rmi };
        if (entries.length) this.showLast(entries[entries.length - 1], false);
        this.lastSeq = j.data.counters.last;
        this.renderCounts();
      });
    },
    push(t) {
      if (t.seq && t.seq <= this.lastSeq) return;
      if (t.seq) this.lastSeq = Math.max(this.lastSeq, t.seq);
      this.counts[t.channel.toLowerCase()]++;
      this.renderCounts();
      this.showLast(t, true);
      if (this.isOpen()) this.prepend([t]);
    },
    showLast(t, pulse) {
      const el = CL.$("#dock-last");
      if (!el) return;
      el.innerHTML = `${CL.chan(t.channel)}<code>${CL.esc(t.request)}</code><span class="ms">${t.ok ? "" : "échec · "}${t.durationMs} ms</span>`;
      if (pulse) {
        const d = CL.$(".net-dock");
        d.classList.remove("dock-pulse");
        void d.offsetWidth;
        d.classList.add("dock-pulse");
      }
    },
    renderCounts() {
      const a = CL.$("#dock-tcp"), b = CL.$("#dock-rmi");
      if (a) a.textContent = "TCP " + this.counts.tcp;
      if (b) b.textContent = "RMI " + this.counts.rmi;
    },
    isOpen() {
      return CL.$("#inspector").classList.contains("open");
    },
    toggle(force) {
      const open = force === undefined ? !this.isOpen() : force;
      CL.$("#inspector").classList.toggle("open", open);
      CL.$("#dock-open").setAttribute("aria-expanded", open);
      CL.$("#dock-open").textContent = open ? "Masquer" : "Voir les échanges";
      clearInterval(this.timer);
      if (open) {
        this.loadAll();
        this.timer = setInterval(() => this.poll(), 1500);
      }
    },
    async loadAll() {
      const j = await fetch("/api/monitor?after=0").then((r) => r.json()).catch(() => null);
      if (!j || !j.ok) return;
      const list = CL.$("#insp-list");
      const entries = j.data.entries.slice(-40).reverse();
      list.innerHTML = entries.length ? entries.map((t) => CL.frame(t)).join("") : '<p class="muted">Aucun échange pour l\'instant.</p>';
      this.lastSeq = Math.max(this.lastSeq, j.data.counters.last);
    },
    async poll() {
      const j = await fetch("/api/monitor?after=" + this.lastSeq).then((r) => r.json()).catch(() => null);
      if (!j || !j.ok || !j.data.entries.length) return;
      this.lastSeq = j.data.counters.last;
      this.counts = { tcp: j.data.counters.tcp, rmi: j.data.counters.rmi };
      this.renderCounts();
      this.showLast(j.data.entries[j.data.entries.length - 1], true);
      this.prepend(j.data.entries);
    },
    prepend(entries) {
      const list = CL.$("#insp-list");
      if (list.querySelector("p.muted")) list.innerHTML = "";
      entries.forEach((t) => list.insertAdjacentHTML("afterbegin", CL.frame(t)));
      CL.$$(".frame", list).slice(60).forEach((f) => f.remove());
    },
  };

  // ------------------------------------------------------------------
  // En-tête, voyants et pied de page
  // ------------------------------------------------------------------
  const LOGO = `<svg class="logo-mark" viewBox="0 0 34 34" aria-hidden="true">
      <rect x="1" y="1" width="32" height="32" rx="9" fill="#FFFFFF" fill-opacity=".08" stroke="#FFFFFF" stroke-opacity=".35"/>
      <path d="M7 13 H27" stroke="#0F9D8F" stroke-width="3.2" stroke-linecap="round" stroke-dasharray="5 4"/>
      <path d="M7 21 H27" stroke="#E2A400" stroke-width="3.2" stroke-linecap="round"/>
    </svg>`;

  async function renderHeader() {
    const header = CL.$("#site-header");
    if (!header) return;
    const page = document.body.dataset.page || "";
    const me = await CL.api("/api/me");
    CL.user = me.ok ? me.data : null;
    const u = CL.user;
    const links = [
      ["index", "index.html", "Accueil"],
      ["cars", "cars.html", "Voitures"],
    ];
    if (u) links.push(["reservations", "reservations.html", "Mes réservations"]);
    if (u && u.role === "ADMIN") links.push(["admin", "admin.html", "Administration"]);


    const initials = u ? u.fullName.split(/\s+/).map((p) => p[0]).slice(0, 2).join("").toUpperCase() : "";
    header.className = "site-header";
    header.innerHTML = `<div class="container bar">
        <a class="logo" href="index.html">${LOGO}CarLink</a>
        <nav class="nav" id="nav" aria-label="Navigation principale">
          ${links.map(([k, href, label]) => `<a href="${href}"${k === page ? ' aria-current="page"' : ""}${k === "architecture" ? ' class="nav-arch"' : ""}>${label}</a>`).join("")}
        </nav>
        <div class="lights" aria-label="État des serveurs">
          <span class="light tcp" id="light-tcp" title="Serveur TCP du catalogue"><i></i>TCP :5000</span>
          <span class="light rmi" id="light-rmi" title="Serveur RMI"><i></i>RMI :1099</span>
        </div>
        <div class="user-area">
          ${u
            ? `<span class="user-chip${u.role === "ADMIN" ? " role-admin" : ""}"><span class="avatar">${CL.esc(initials)}</span><span class="name">${CL.esc(u.fullName.split(" ")[0])}</span></span>
               <button class="btn btn-ghost btn-sm" id="logout">Déconnexion</button>`
            : `<a class="btn btn-ghost btn-sm" href="login.html">Connexion</a><a class="btn btn-rmi btn-sm" href="register.html">Créer un compte</a>`}
        </div>
        <button class="menu-toggle" id="menu-toggle" aria-label="Menu" aria-expanded="false" aria-controls="nav">
          <svg width="24" height="24" viewBox="0 0 24 24"><path d="M3 6h18M3 12h18M3 18h18" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
        </button>
      </div>`;
    const lo = CL.$("#logout");
    if (lo)
      lo.onclick = async () => {
        await CL.api("/api/logout", {});
        location.href = "index.html";
      };
    CL.$("#menu-toggle").onclick = (e) => {
      const nav = CL.$("#nav");
      nav.classList.toggle("open");
      e.currentTarget.setAttribute("aria-expanded", nav.classList.contains("open"));
    };
    refreshLights();
    setInterval(refreshLights, 8000);
  }

  async function refreshLights() {
    const j = await fetch("/api/status").then((r) => r.json()).catch(() => null);
    const set = (id, s) => {
      const el = CL.$(id);
      if (!el) return;
      el.classList.toggle("on", !!(s && s.online));
      el.classList.toggle("off", !(s && s.online));
      el.title = s ? (s.online ? "En ligne, " + s.ms + " ms" : "Hors ligne : démarrez CarLinkServerMain") : "Serveur web injoignable";
    };
    set("#light-tcp", j && j.data && j.data.tcp);
    set("#light-rmi", j && j.data && j.data.rmi);
    CL.status = j && j.data;
    document.dispatchEvent(new CustomEvent("cl:status", { detail: CL.status }));
  }

  function renderFooter() {
    const f = CL.$("#site-footer");
    if (!f) return;
    f.className = "site-footer";
    f.innerHTML = `<div class="container spread">
      <span>CarLink — projet de Développement d'applications réparties (TCP Sockets et Java RMI)</span>
  </div>`;

  }

  // ------------------------------------------------------------------
  // Illustration SVG d'une voiture (vue de profil), selon la catégorie
  // ------------------------------------------------------------------
  function shade(hex, pct) {
    let h = (hex || "#5E6670").replace("#", "");
    if (h.length === 3) h = h.split("").map((c) => c + c).join("");
    const n = parseInt(h, 16);
    let r = (n >> 16) & 255, g = (n >> 8) & 255, b = n & 255;
    const t = pct < 0 ? 0 : 255, p = Math.abs(pct) / 100;
    r = Math.round((t - r) * p + r);
    g = Math.round((t - g) * p + g);
    b = Math.round((t - b) * p + b);
    return "#" + ((1 << 24) | (r << 16) | (g << 8) | b).toString(16).slice(1);
  }

  const SHAPES = {
    // carrosserie, vitrage, montant, roues [x arrière, x avant], phare, feu
    Citadine: {
      body: "M44 122 L44 94 Q46 80 60 74 L94 48 Q102 42 114 42 L234 42 Q248 42 260 52 L296 78 L342 86 Q364 90 366 106 L366 122 Z",
      glass: "M108 52 L230 52 Q240 52 248 60 L272 80 L92 80 Z",
      pillar: 178, g: [52, 80], wheels: [112, 300], light: [350, 92], tail: [46, 88],
    },
    Berline: {
      body: "M30 120 L30 98 Q32 88 48 86 L102 82 L140 52 Q148 46 160 46 L250 46 Q262 46 272 54 L306 82 L352 88 Q372 92 374 106 L374 120 Z",
      glass: "M152 56 L248 56 Q256 56 262 62 L284 82 L122 82 Z",
      pillar: 204, g: [56, 82], wheels: [96, 308], light: [358, 94], tail: [32, 92],
    },
    SUV: {
      body: "M38 124 L38 72 Q38 52 58 50 L98 46 Q106 30 122 30 L252 30 Q266 30 276 42 L302 72 L350 80 Q370 84 372 100 L372 124 Z",
      glass: "M106 40 L248 40 Q258 40 266 50 L284 72 L98 72 L98 54 Q98 42 106 40 Z",
      pillar: 184, g: [40, 72], wheels: [108, 304], light: [356, 88], tail: [40, 80],
    },
  };
  SHAPES.Utilitaire = SHAPES.SUV;

  CL.carArt = function (car, opts) {
    opts = opts || {};
    const s = SHAPES[car.category] || SHAPES.Citadine;
    const c = car.color || "#5E6670";
    const dark = shade(c, -38), light = shade(c, 35), arch = shade(c, -55);
    // Vitres plus claires sur les carrosseries sombres pour qu'elles restent visibles
    const n = parseInt(c.replace("#", "").padEnd(6, "0").slice(0, 6), 16);
    const lum = 0.299 * ((n >> 16) & 255) + 0.587 * ((n >> 8) & 255) + 0.114 * (n & 255);
    const glass = lum < 70 ? "#7D90AA" : "#1D2B3E";
    const wheel = (x) => `
      <circle cx="${x}" cy="122" r="29" fill="${arch}"/>
      <circle cx="${x}" cy="124" r="25" fill="#1A2029"/>
      <circle cx="${x}" cy="124" r="13" fill="#C9D0DA"/>
      <circle cx="${x}" cy="124" r="4" fill="#5B6574"/>`;
    return `<svg viewBox="0 0 400 165" role="img" aria-label="${CL.esc(car.brand + " " + car.model)}"${opts.cls ? ` class="${opts.cls}"` : ""}>
      <ellipse cx="205" cy="150" rx="178" ry="9" fill="#0B1D36" opacity=".12"/>
      <path d="${s.body}" fill="${c}" stroke="${dark}" stroke-width="2" stroke-linejoin="round"/>
      <path d="${s.glass}" fill="${glass}" opacity=".86"/>
      <rect x="${s.pillar - 3}" y="${s.g[0]}" width="6" height="${s.g[1] - s.g[0]}" fill="${c}"/>
      <path d="M${s.wheels[0] + 36} 96 H${s.wheels[1] - 34}" stroke="${light}" stroke-width="2" opacity=".7"/>
      <path d="M${s.pillar} 86 V118" stroke="${dark}" stroke-width="1.5" opacity=".6"/>
      <rect x="${s.light[0]}" y="${s.light[1]}" width="14" height="7" rx="3" fill="#FFF4C7"/>
      <rect x="${s.tail[0]}" y="${s.tail[1]}" width="6" height="10" rx="2" fill="#D2342B"/>
      ${wheel(s.wheels[0])}${wheel(s.wheels[1])}
    </svg>`;
  };

  // ------------------------------------------------------------------
  // Carte voiture (utilisée sur l'accueil et le catalogue)
  // ------------------------------------------------------------------
  CL.carCard = function (c) {
    const flag = !c.active
      ? '<span class="status status-off flag">Désactivée</span>'
      : c.availableToday
      ? '<span class="status status-ok flag">Libre aujourd\'hui</span>'
      : '<span class="status status-mute flag">Louée aujourd\'hui</span>';
    return `<button class="car-card${c.active ? "" : " inactive"}" data-id="${c.id}" type="button">
      <div class="car-art">${flag}${CL.carArt(c)}</div>
      <div class="car-body">
        <div class="car-title"><h3>${CL.esc(c.brand)} ${CL.esc(c.model)}</h3><span class="year">${c.year}</span></div>
        <div class="specs"><span class="spec">${CL.esc(c.category)}</span><span class="spec">${CL.esc(c.transmission)}</span><span class="spec">${CL.esc(c.fuel)}</span><span class="spec">${c.seats} places</span></div>
        <div class="price"><strong>${priceFmt.format(c.pricePerDay)}</strong><span>TND / jour</span></div>
      </div>
    </button>`;
  };

  // ------------------------------------------------------------------
  // Démarrage
  // ------------------------------------------------------------------
  CL.ready = new Promise((resolve) => {
    document.addEventListener("DOMContentLoaded", async () => {
      renderFooter();
      await renderHeader();
      resolve(CL.user);
    });
  });
})();
