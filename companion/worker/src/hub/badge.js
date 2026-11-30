// A phone's picture and colour on the family page. Kept apart from the phone's settings: nothing here is ever sent to a phone.
export const COLOURS = ["#185fa5", "#8e3b8f", "#2f7d4f", "#b45309", "#0f766e", "#a32d5b"];
export const PIC_MAX = 80_000;   // characters: the page sends a 128 pixel square, usually under 12,000
// only a bitmap, as base64: never SVG (which can carry script) or an address to fetch from somewhere else
const PIC = /^data:image\/(jpeg|png);base64,[A-Za-z0-9+/]+={0,2}$/;
export const defaultColour = (index) => COLOURS[((index % COLOURS.length) + COLOURS.length) % COLOURS.length];
export function clean(have, change) {
  const out = { ...(have ?? {}) };
  if (change?.colour !== undefined) { if (!COLOURS.includes(change.colour)) throw new Error("choose one of the colours offered"); out.colour = change.colour; }
  if (change?.pic !== undefined) {
    if (change.pic === null) delete out.pic;
    else { if (typeof change.pic !== "string" || change.pic.length > PIC_MAX || !PIC.test(change.pic)) throw new Error("that picture could not be used"); out.pic = change.pic; }
  }
  return out;
}
