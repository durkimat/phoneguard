/* Phone Guard card: lists every Phone Guard phone with Find, Track and Message.
 * Add it to a dashboard as: type: custom:phoneguard-card
 * Phones are found automatically; new phones appear without editing the card. */
const PG_DOMAIN = "phoneguard_companion";

class PhoneGuardCard extends HTMLElement {
  setConfig(config) {
    this._config = config || {};
    this._open = this._open || {};
    this._status = this._status || {};
  }

  getCardSize() {
    return 3;
  }

  static getStubConfig() {
    return {};
  }

  set hass(hass) {
    this._hass = hass;
    // Do not rebuild while someone is typing a message.
    if (this.shadowRoot && this.shadowRoot.activeElement && this.shadowRoot.activeElement.tagName === "INPUT") {
      return;
    }
    this._render();
  }

  _phones() {
    const hass = this._hass;
    const byDevice = {};
    for (const [id, ent] of Object.entries(hass.entities || {})) {
      if (ent.platform !== PG_DOMAIN || !ent.device_id) continue;
      (byDevice[ent.device_id] = byDevice[ent.device_id] || []).push(id);
    }
    const phones = [];
    for (const [deviceId, ids] of Object.entries(byDevice)) {
      const pick = (domain, test) => ids.find((i) => i.startsWith(domain + ".") && (!test || test(i)));
      const device = (hass.devices || {})[deviceId];
      const battery = ids.find((i) => {
        const s = hass.states[i];
        return i.startsWith("sensor.") && s && s.attributes.device_class === "battery";
      });
      phones.push({
        deviceId,
        name: (device && (device.name_by_user || device.name)) || "Phone",
        tracker: pick("device_tracker"),
        battery,
        ring: pick("button", (i) => hass.entities[i].translation_key === "ring_phone" || i.endsWith("_ring_phone")),
        track: pick("button", (i) => i.endsWith("_track_now")),
        message: pick("notify", () => true),
      });
    }
    return phones.sort((a, b) => a.name.localeCompare(b.name));
  }

  _esc(text) {
    return String(text).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
  }

  _press(entityId, deviceId, doneText) {
    this._hass
      .callService("button", "press", { entity_id: entityId })
      .then(() => this._say(deviceId, doneText))
      .catch((err) => this._say(deviceId, err && err.message ? err.message : "That did not work"));
  }

  _send(phone, text) {
    if (!text.trim()) return;
    this._hass
      .callService("notify", "send_message", { entity_id: phone.message, message: text.trim() })
      .then(() => {
        this._open[phone.deviceId] = false;
        this._say(phone.deviceId, "Message sent");
      })
      .catch((err) => this._say(phone.deviceId, err && err.message ? err.message : "That did not work"));
  }

  _say(deviceId, text) {
    this._status[deviceId] = text;
    this._render(true);
    clearTimeout(this._timer);
    this._timer = setTimeout(() => {
      this._status = {};
      this._render(true);
    }, 6000);
  }

  _render(force) {
    if (!this._hass) return;
    if (!this.shadowRoot) this.attachShadow({ mode: "open" });
    if (
      !force &&
      this.shadowRoot.activeElement &&
      this.shadowRoot.activeElement.tagName === "INPUT"
    ) {
      return;
    }
    const hass = this._hass;
    const phones = this._phones();
    const rows = phones
      .map((p) => {
        const loc = p.tracker && hass.states[p.tracker] ? hass.states[p.tracker].state.replace("_", " ") : "";
        const bat = p.battery && hass.states[p.battery] ? hass.states[p.battery].state : "";
        const detail = [loc && loc !== "unknown" ? this._esc(loc) : "", /^\d/.test(bat) ? bat + "%" : ""]
          .filter(Boolean)
          .join(" · ");
        const say = this._status[p.deviceId];
        return `<div class="phone" data-d="${this._esc(p.deviceId)}">
          <div class="head"><span class="name">${this._esc(p.name)}</span><span class="detail">${detail}</span></div>
          <div class="actions">
            ${p.ring ? `<button data-a="ring">Find</button>` : ""}
            ${p.track ? `<button data-a="track">Track now</button>` : ""}
            ${p.message ? `<button data-a="msg">Message</button>` : ""}
          </div>
          ${
            this._open[p.deviceId]
              ? `<div class="compose"><input maxlength="200" placeholder="Short message" /><button data-a="send">Send</button></div>`
              : ""
          }
          ${say ? `<div class="say">${this._esc(say)}</div>` : ""}
        </div>`;
      })
      .join("");
    this.shadowRoot.innerHTML = `
      <style>
        ha-card { padding: 4px 16px 12px; }
        h2 { font-size: 1.1em; font-weight: 500; margin: 12px 0 4px; }
        .phone { padding: 12px 0; border-top: 1px solid var(--divider-color); }
        .phone:first-of-type { border-top: 0; }
        .head { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; }
        .name { font-weight: 500; }
        .detail { color: var(--secondary-text-color); font-size: 0.9em; text-transform: capitalize; }
        .actions, .compose { display: flex; gap: 8px; margin-top: 10px; }
        button { font: inherit; padding: 8px 14px; border-radius: 8px; cursor: pointer;
          border: 1px solid var(--divider-color); background: var(--card-background-color);
          color: var(--primary-text-color); }
        button:hover { border-color: var(--primary-color); }
        input { flex: 1; font: inherit; padding: 8px; border-radius: 8px; min-width: 0;
          border: 1px solid var(--divider-color); background: var(--card-background-color);
          color: var(--primary-text-color); }
        .say { margin-top: 8px; font-size: 0.9em; color: var(--secondary-text-color); }
        .none { padding: 16px 0; color: var(--secondary-text-color); }
      </style>
      <ha-card>
        <h2>${this._esc(this._config.title || "Phone Guard")}</h2>
        ${rows || `<div class="none">No Phone Guard phones found. Add the Phone Guard Companion integration first.</div>`}
      </ha-card>`;
    this.shadowRoot.querySelectorAll("button").forEach((b) => {
      b.addEventListener("click", () => {
        const wrap = b.closest(".phone");
        const phone = phones.find((p) => p.deviceId === wrap.dataset.d);
        const action = b.dataset.a;
        if (action === "ring") this._press(phone.ring, phone.deviceId, "Ringing the phone");
        else if (action === "track") this._press(phone.track, phone.deviceId, "Tracking for a few minutes");
        else if (action === "msg") {
          this._open[phone.deviceId] = !this._open[phone.deviceId];
          this._render(true);
          const input = this.shadowRoot.querySelector(`.phone[data-d="${phone.deviceId}"] input`);
          if (input) input.focus();
        } else if (action === "send") {
          this._send(phone, wrap.querySelector("input").value);
        }
      });
    });
    this.shadowRoot.querySelectorAll("input").forEach((i) =>
      i.addEventListener("keydown", (e) => {
        if (e.key === "Enter") i.closest(".phone").querySelector('[data-a="send"]').click();
      })
    );
  }
}

if (!customElements.get("phoneguard-card")) {
  customElements.define("phoneguard-card", PhoneGuardCard);
  window.customCards = window.customCards || [];
  window.customCards.push({
    type: "phoneguard-card",
    name: "Phone Guard",
    description: "Find, track and message your Phone Guard phones.",
  });
}
