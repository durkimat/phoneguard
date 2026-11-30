// How the companion introduces itself to the free map services it asks on a phone's behalf (OpenStreetMap's map pictures and place searches,
// Transitous, postcodes.io). Their rules ask for the application's name, version and a way to reach the people who make it: the project's public page.
// The owner agreed to that on 2026-11-30. Nothing about the family or this companion is in it.
import { COMPANION_VERSION } from "./version.js";
export const UA = { "user-agent": `PhoneGuardCompanion/${COMPANION_VERSION} (+https://github.com/durkimat/phoneguard)` };
