<!--
  One primary-navigation entry, shared by the sidebar (>=690px) and the bottom
  tab bar (<690px).

  THE SAME MARKUP SERVES BOTH FORMS ON PURPOSE
  --------------------------------------------
  The prototype does exactly this: a single `.navitem` block (`<b><i class="ph
  ph-house"></i></b>Home`) and then CSS moves the icon above the label on mobile
  and to its left inside the sidebar (`4803`, `4678` in the prototype CSS). Two
  separate components would drift the moment a label or an icon changes, so this
  one renders the prototype's own structure and lets `home.css` place it.

  RENDERED AS A ROUTER-LINK, NOT A BUTTON
  ---------------------------------------
  These are real destinations, so they get real anchors: middle-click, open in
  new tab, and the browser's own link affordances keep working. `aria-current`
  is set from the active flag so a screen reader announces which tab you are on
  (contract 12 section4.2 - decorative icon is `aria-hidden`, the label carries the
  meaning).
-->

<template>
  <RouterLink
    class="navitem"
    :class="{ active }"
    :to="to"
    :aria-current="active ? 'page' : undefined"
  >
    <b>
      <AppIcon :name="icon" />
    </b>
    <span class="navlabel">{{ label }}</span>
  </RouterLink>
</template>

<script setup>
import AppIcon from '../common/AppIcon.vue'

defineProps({
  /** Route path, e.g. `/fridge`. */
  to: { type: String, required: true },
  /** Phosphor-style glyph name, resolved by `AppIcon`. */
  icon: { type: String, required: true },
  /** Visible label from `i18n/en.js` -> `shell.nav.*`. */
  label: { type: String, required: true },
  /** True when this entry owns the current route. */
  active: { type: Boolean, default: false },
})
</script>
