// A phone's picture (or initials) in its colour, and making a small square picture out of a photo.
import { h } from "/ui.js";

export const face = ({ pic, initials, colour }, size = 40) => h("span", { class: "face", style: `--c:${colour};width:${size}px;height:${size}px;font-size:${Math.round(size * 0.38)}px` },
  pic && pic.startsWith("data:image/") ? h("img", { src: pic, alt: "" }) : initials);

/** The middle square of a photo, 128 pixels, as a small JPEG. Drawing it afresh also drops whatever the photo file carried (place, camera, time). */
export async function squarePicture(file, size = 128) {
  const img = await createImageBitmap(file, { imageOrientation: "from-image" }), side = Math.min(img.width, img.height);
  const c = document.createElement("canvas"); c.width = size; c.height = size;
  const g = c.getContext("2d"); g.fillStyle = "#fff"; g.fillRect(0, 0, size, size);
  g.drawImage(img, (img.width - side) / 2, (img.height - side) / 2, side, side, 0, 0, size, size);
  return c.toDataURL("image/jpeg", 0.85);
}
