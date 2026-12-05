<!--
  Icon set for the app shell and the home dashboard.

  WHY A HAND-ROLLED REGISTRY
  --------------------------
  Contract 12 section 2 names Phosphor as the icon family and shows it as a ligature
  icon font (`.ph.ph-house`). That font is a 196 KB base64 blob in the
  prototype, and section 2.1 sets a hard performance rule: only ship the glyphs that
  are actually used. FE-0 never produced a font subset (the delivery note is in
  `contracts/12` section 2.1), and `LoginView.vue` / `FamilyView.vue` already set the
  house style: inline `<svg>` carrying the *Phosphor class names*, so a future
  `MLIcon` can swap the element without touching any template.

  This component centralises that pattern for UI03 + the shell: one place to
  add a glyph, one `stroke-width`, one size model (`1em`, driven by
  `font-size`, exactly like the icon font it replaces).

  USAGE
    <AppIcon name="snowflake" />
  The root keeps `class="ph ph-<name>"`, so prototype-derived CSS such as
  `.navitem .ph { font-size: 20px }` keeps working verbatim.

  ICONS ARE PATHS, NOT PATHS + CIRCLES
  ------------------------------------
  Every glyph is a plain list of `d` strings. Circles are written as two arc
  segments (`M cx-r cy a r r 0 1 1 2r 0 a r r 0 1 1 -2r 0`) so the template
  stays a single `v-for` and no glyph needs a bespoke `<circle>`/`<rect>`.
  Fills are never used - the whole set is stroke-only, like Phosphor "regular".
-->

<template>
  <svg class="ph" :class="`ph-${name}`" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <path v-for="(d, index) in paths" :key="index" :d="d" />
  </svg>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** Phosphor-style name without the `ph-` prefix, e.g. `house`. */
  name: { type: String, required: true },
})

/**
 * The used subset - 26 glyphs, not 1 500. Keep alphabetical so a missing name
 * is easy to spot.
 *
 * @type {Record<string, string[]>}
 */
const ICONS = Object.freeze({
  'arrow-clockwise': ['M20 12a8 8 0 1 1-2.6-5.9', 'M20 4v4.4h-4.4'],
  'arrow-left': ['M20 12H5', 'M11 6l-6 6 6 6'],
  'arrow-right': ['M4 12h15', 'M13 6l6 6-6 6'],
  basket: [
    'M3.2 10.6h17.6l-1.7 7.9a2 2 0 0 1-2 1.6H6.9a2 2 0 0 1-2-1.6z',
    'M8.4 10.6 12 3.6l3.6 7',
  ],
  'bowl-food': [
    'M2.75 11.5h18.5a9.25 9.25 0 0 1-18.5 0z',
    'M6.5 21h11',
    'M8.75 8.5c0-1.6 1.75-1.6 1.75-3.2M12 8.5c0-1.6 1.75-1.6 1.75-3.2M15.25 8.5c0-1.6 1.75-1.6 1.75-3.2',
  ],
  'calendar-check': [
    'M3.6 8a2 2 0 0 1 2-2h12.8a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5.6a2 2 0 0 1-2-2z',
    'M3.6 10.2h16.8',
    'M8.2 3.6v3M15.8 3.6v3',
    'M8.8 15l2.2 2.2 4.2-4.8',
  ],
  'calendar-plus': [
    'M3.6 8a2 2 0 0 1 2-2h12.8a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5.6a2 2 0 0 1-2-2z',
    'M3.6 10.2h16.8',
    'M8.2 3.6v3M15.8 3.6v3',
    'M12 12.8v4.4M9.8 15h4.4',
  ],
  'caret-right': ['M9.5 6.5 15.5 12l-6 5.5'],
  'chat-circle': [
    'M12 3.6a8.4 8.4 0 0 1 0 16.8c-1.4 0-2.8-.3-4-.9L3.6 21l1.3-4.7A8.4 8.4 0 0 1 12 3.6z',
  ],
  check: ['M5 12.5l4.5 4.5L19 7'],
  'check-circle': [
    'M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0',
    'M8.2 12.2l2.6 2.6 5-5.6',
  ],
  'check-square': [
    'M4.6 6.6a2 2 0 0 1 2-2h10.8a2 2 0 0 1 2 2v10.8a2 2 0 0 1-2 2H6.6a2 2 0 0 1-2-2z',
    'M8.4 12l2.6 2.6 4.6-5.4',
  ],
  'circle-notch': ['M12 3.6a8.4 8.4 0 1 1-5.9 2.4'],
  clock: [
    'M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0',
    'M12 7.4v4.9l3.4 2',
  ],
  'fork-knife': [
    'M6.5 3.5v5a2.4 2.4 0 0 1-4.8 0v-5',
    'M4.1 10.9V20.5',
    'M18.4 3.5c1.8 1.3 2.8 3.4 2.8 5.7 0 2.1-1.1 3.7-2.8 4.3v7',
  ],
  house: ['M4 10.4 12 3.8l8 6.6V19a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z', 'M9.75 21v-6.5h4.5V21'],
  'house-line': ['M4 10.4 12 3.8l8 6.6V19a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z', 'M9.75 21v-6.5h4.5V21'],
  leaf: [
    'M4.5 19.5c0-8 5.5-13 15-13 0 9-4.6 14-11.4 14-1.5 0-3.6-.4-3.6-1z',
    'M4.5 19.5C8 16 12 13.4 16 12',
  ],
  // WeekView meal rows + dish search (2026-12). Sunrise/sun/moon mirror the
  // screenshot's breakfast/lunch/dinner glyphs; the search icon needs a
  // separated lens circle and handle so it cannot read as a clock.
  moon: ['M20.2 14.6A8.4 8.4 0 0 1 9.4 3.8a8.4 8.4 0 1 0 10.8 10.8z'],
  'magnifying-glass': ['M15.8 15.8 21 21', 'M10.8 3.6a7.2 7.2 0 1 0 0 14.4 7.2 7.2 0 0 0 0-14.4z'],
  sun: [
    'M12 6.8a5.2 5.2 0 1 0 0 10.4 5.2 5.2 0 0 0 0-10.4z',
    'M12 2.6v2M12 19.4v2M2.6 12h2M19.4 12h2M5.2 5.2l1.4 1.4M17.4 17.4l1.4 1.4M18.8 5.2l-1.4 1.4M6.6 17.4l-1.4 1.4',
  ],
  sunrise: [
    'M12 9.4a4.4 4.4 0 0 0-4.4 4.4h8.8A4.4 4.4 0 0 0 12 9.4z',
    'M3.6 17h16.8',
    'M12 3.4v2.6M6.2 6l1.8 1.8M17.8 6 16 7.8',
  ],
  plant: [
    'M12 21v-6.5',
    'M12 14.5c-3.6 0-6-2.1-6-5.3 3.6 0 6 2.1 6 5.3z',
    'M12 14.5c3.6 0 6-2.1 6-5.3-3.6 0-6 2.1-6 5.3z',
  ],
  plus: ['M12 5v14M5 12h14'],
  'shopping-bag-open': [
    'M4.7 8.5h14.6l-1.1 10.6a2 2 0 0 1-2 1.8H7.8a2 2 0 0 1-2-1.8z',
    'M8.6 8.5V6.6a3.4 3.4 0 0 1 6.8 0v1.9',
  ],
  'sign-out': [
    'M14.5 5.5h3a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-3',
    'M3.6 12h10.8',
    'M10.4 7.6 14.8 12l-4.4 4.4',
  ],
  snowflake: [
    'M12 2.6v18.8',
    'M4.2 7.3 19.8 16.7',
    'M19.8 7.3 4.2 16.7',
    'M9.5 4.2 12 6.7l2.5-2.5',
    'M9.5 19.8 12 17.3l2.5 2.5',
  ],
  'users-three': [
    'M9.4 7.6a2.6 2.6 0 1 0 5.2 0 2.6 2.6 0 1 0-5.2 0',
    'M3.3 10.3a2.2 2.2 0 1 0 4.4 0 2.2 2.2 0 1 0-4.4 0',
    'M16.3 10.3a2.2 2.2 0 1 0 4.4 0 2.2 2.2 0 1 0-4.4 0',
    'M7.6 20c0-2.9 2-5 4.4-5s4.4 2.1 4.4 5',
    'M1.9 19.6c0-2.4 1.6-4.1 3.8-4.1',
    'M18.3 15.5c2.2 0 3.8 1.7 3.8 4.1',
  ],
  'warning-circle': [
    'M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0',
    'M12 7.6v5.2',
    'M12 16.4h.01',
  ],
  'wifi-slash': [
    'M3.4 8.6a15 15 0 0 1 5.4-3',
    'M15.1 5.6a15 15 0 0 1 5.5 3',
    'M6.2 12.3a10.5 10.5 0 0 1 3.6-1.7',
    'M15.6 10.7c.8.4 1.5 1 2.2 1.6',
    'M9.4 15.9a4.8 4.8 0 0 1 5.2 0',
    'M12 19.6h.01',
    'M3.6 3.6l16.8 16.8',
  ],
})

/** Unknown names render the spinner arc instead of a hole in the layout. */
const FALLBACK = ICONS['circle-notch']

const paths = computed(() => ICONS[props.name] || FALLBACK)
</script>
