/* Page d'accueil : route à deux voies + voitures libres aujourd'hui (via TCP). */
(async function () {
  const { $, esc } = CL;

  // Dates par défaut du formulaire de recherche
  const start = CL.addDays(CL.today(), 1);
  $("#h-start").value = start;
  $("#h-start").min = CL.today();
  $("#h-end").value = CL.addDays(start, 3);
  $("#h-end").min = CL.today();

  // Illustration : une route avec la voie TCP (pointillés sarcelle) et la voie RMI (ambre)
  const car = { brand: "CarLink", model: "", category: "SUV", color: "#F4F6F9" };
  const inner = CL.carArt(car).replace("<svg ", '<svg x="118" y="92" width="470" ');
  $("#road").innerHTML = `
    <svg viewBox="0 80 600 260" preserveAspectRatio="xMidYMax meet">
      <defs><linearGradient id="rg" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="#132C4D"/><stop offset="1" stop-color="#0A1A30"/></linearGradient></defs>
      <rect x="0" y="236" width="600" height="104" fill="url(#rg)"/>
      <path d="M0 272 H600" stroke="#0F9D8F" stroke-width="5" stroke-dasharray="34 20"/>
      <path d="M0 312 H600" stroke="#E2A400" stroke-width="5"/>
      <text x="18" y="262" fill="#4FD1C2" font-size="13" font-weight="700" font-family="Archivo, sans-serif">TCP : catalogue</text>
      <text x="18" y="302" fill="#FFC940" font-size="13" font-weight="700" font-family="Archivo, sans-serif">RMI : réservations</text>
      <g class="hero-car">${inner}</g>
    </svg>`;

  await CL.ready;
  const cmd = "/api/cars?available=1";
  const j = await CL.api(cmd);
  const box = $("#featured");
  if (!j.ok) {
    box.innerHTML = `<div class="empty"><h3>Catalogue indisponible</h3><p>${esc(j.error)}</p></div>`;
    return;
  }
  $("#featured-via").innerHTML = `${CL.chan("TCP")} `;
  box.innerHTML = j.data.slice(0, 4).map(CL.carCard).join("");
  box.addEventListener("click", (e) => {
    const card = e.target.closest(".car-card");
    if (card) location.href = "cars.html?car=" + card.dataset.id;
  });
})();
