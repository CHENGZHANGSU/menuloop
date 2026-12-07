<!--
  UI09 - Shopping list (route `/shopping`, requirements F02-F07, contract 02
  section F v1.10.0).

  VISUAL SOURCES
    Screen 44   Shopping list .................... summary card, "To buy" / "Already at home"
    Screen 45   Shopping item and stock deduction  the three columns + allocations
    Screen 46   Add shopping item drawer ......... ingredient / quantity / unit / category
    Screen 47   Confirm purchases dialog ......... actual amounts before stocking
    Screen 48   Menu changed dialog .............. "Update shopping list?" + the delta
    Screen 115  Shop by section .................. the same rows grouped under headings
    Screen 116  Mark item as bought drawer ....... actual amount + use-by date
    Screen 120  Groceries added to fridge ........ the success acknowledgement

  HARD RULES BAKED INTO THIS FILE
    1. THE SERVER OWNS EVERY QUANTITY. `requiredQuantity`, `allocatedQuantity`,
       `purchaseQuantity` and every `allocations[].quantity` are decimal STRINGS.
       They are rendered verbatim next to `unit` ("150 g", never "150"), and this
       view never subtracts `required - allocated`, never converts a unit and never
       plans a stock deduction (iron rules 4, 5 and 6).
       The ONLY numeric read of `purchaseQuantity` is a zero/non-zero test used to
       choose between the prototype's "To buy" and "Already at home" sections
       (Screen 44). Nothing derived from it is displayed or sent.
    2. ONE ROW PER (ingredient, dimension). An ingredient may appear twice with
       different units; both rows are rendered, never merged, because
       `unitNeedsConfirm` is what tells the user "this line may not be the whole
       story" (04 section 10). The flag is marked ON THE ROW and, separately,
       summarised at the top so it cannot be missed.
    3. `groupedByCategory` IS THE SERVER'S GROUPING when present; the local
       regroup is only a fallback for a flat payload. Category headings come from
       the enum label table, never from a concatenated enum value.
    4. STOCKING GOES THROUGH `/purchase` ONLY (F06). That call is the one that
       creates a batch, and it is idempotent under strategy A, so a retried
       confirmation cannot add the groceries twice. `expiryDate` is optional
       (ruling F-c: the server defaults to today + 7) and the response's
       `batch.expiryDate` is what the toast reports - the client never guesses it.
    5. `menu-changed` IS A RECONCILIATION REFRESH (ruling F-d), not a "the menu was
       edited" event. No endpoint can edit a confirmed menu, so the dialog says
       what actually happens ("refresh against your current menu and stock") and
       the result is described with the server's own
       `changed{updated,added,cancelled,untouched}` delta instead of a generic
       "done". Bought and hand-added rows are explicitly promised to be untouched
       (04 section 14 invariants 1 and 2).
    6. EVERY WRITE IS AWAITED AND EVERY FAILURE IS VISIBLE. The 409xx family shows
       the backend message (contract 05 section 5); 40301 shows a permission toast.
    7. Every user-facing string is English and comes from `i18n/en.js`; colours
       are CSS tokens only; the 690px / 375px breakpoints and the 44px touch
       floor are preserved.

  WHY THE MENU IS FETCHED HERE AT ALL
    Two things on this screen need the menu rather than the list:
      - the heading subtitle ("Tonight's ...") names the dishes, and
      - `POST /decisions/{id}/menu-changed` is keyed by the CYCLE id, which only
        the menu carries (`menu.cycleId`); the shopping list stores `menuId`.
    Both are read-only lookups. A failure simply drops the subtitle and disables
    the refresh button - neither can turn the list into an error page.
-->

<template>
  <AppShell>
    <div class="shopping-view">
      <!-- ================================================================== *
       * Heading - Screen 44
       * ================================================================== -->
      <div class="heading">
        <h1>{{ copy.shoppingTitle }}</h1>
        <p class="subtitle">{{ menuLine || copy.shoppingSubtitle }}</p>
      </div>

      <!-- ================================================================== *
       * Loading - skeleton (contract 05 section5)
       * ================================================================== -->
      <template v-if="phase === 'loading'">
        <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
          <span class="spinner large" aria-hidden="true"></span>
          <span class="small">{{ copy.loadingTitle }}</span>
        </div>
        <div class="skeleton-stack" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-card">
            <div class="skeleton-bar" :style="{ width: `${42 + n * 6}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- ================================================================== *
       * Error - Screen 66 pattern: the server's message + Retry
       * ================================================================== -->
      <div v-else-if="phase === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon name="wifi-slash" />
        </div>
        <div class="card state-card">
          <h3>{{ copy.failedTitle }}</h3>
          <p class="sub">{{ errorMessage }}</p>
        </div>
        <button type="button" class="action full" :disabled="loading" @click="load">
          <AppIcon name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
      </div>

      <!-- ================================================================== *
       * Empty - contract 05 section6 sentence, verbatim + Generate list
       * ================================================================== -->
      <div v-else-if="phase === 'empty'" class="emptystate">
        <div class="empty-art">
          <AppIcon name="basket" />
        </div>
        <div class="card state-card">
          <p class="state-body">{{ copy.empty }}</p>
          <p class="sub">{{ copy.emptyHint }}</p>
        </div>
        <button
          v-if="currentMenuId"
          type="button"
          class="action full"
          :disabled="shopping.generating"
          @click="generateList"
        >
          <span v-if="shopping.generating" class="spinner" aria-hidden="true"></span>
          <AppIcon v-else name="plus" />
          {{ shopping.generating ? copy.generating : copy.generate }}
        </button>
        <RouterLink v-else class="action full" to="/menu/plan">
          <AppIcon name="fork-knife" />
          {{ copy.planFirst }}
        </RouterLink>
      </div>

      <!-- ================================================================== *
       * Ready
       * ================================================================== -->
      <template v-else>
        <!-- Summary card - Screen 44 / 47 -->
        <div class="card tint">
          <div class="row">
            <div>
              <h3>{{ summaryLine }}</h3>
              <p class="sub">{{ copy.shoppingSubtitle }}</p>
            </div>
            <span class="iconbox">
              <AppIcon name="basket" />
            </span>
          </div>
        </div>

        <!-- F04 / 04 section 10: a row whose unit may not cover every dimension
             of the same ingredient. Marked on the row AND summarised here. -->
        <div v-if="confirmRows.length" class="info warm">
          <AppIcon name="warning-circle" />
          <div>
            <strong>{{ copy.unitConfirm }}</strong>
            <p class="sub">{{ copy.unitConfirmHint }}</p>
          </div>
        </div>

        <!-- ============================================================== *
         * To buy - grouped by category (Screens 44 / 115)
         * ============================================================== -->
        <template v-if="toBuySections.length">
          <div class="section-head">
            <h2>{{ copy.toBuyHeading }}</h2>
            <span class="small">{{ format(copy.totalItems, { count: toBuyRows.length }) }}</span>
          </div>

          <template v-for="section in toBuySections" :key="`buy-${section.category}`">
            <div class="section-head category">
              <h2>{{ section.label }}</h2>
            </div>
            <div class="card list">
              <div
                v-for="item in section.items"
                :key="item.id"
                class="lineitem row"
                :class="{ flagged: item.unitNeedsConfirm }"
              >
                <div class="left">
                  <button
                    type="button"
                    class="check"
                    role="checkbox"
                    :aria-checked="isChecked(item.id)"
                    :aria-label="format(copy.markBought, { name: item.ingredientName })"
                    @click="toggleChecked(item)"
                  >
                    <AppIcon v-if="isChecked(item.id)" name="check" />
                  </button>
                  <button
                    type="button"
                    class="rowbody"
                    :aria-label="format(copy.openItem, { name: item.ingredientName })"
                    @click="openDetail(item)"
                  >
                    <h3>{{ item.ingredientName }}</h3>
                    <p class="sub">{{ categoryLabel(item) }}</p>
                    <!-- The unit warning is per ROW, not per ingredient: two rows
                         of the same ingredient can disagree. -->
                    <span v-if="item.unitNeedsConfirm" class="unitflag">
                      <AppIcon name="warning-circle" />
                      {{ copy.unitConfirm }}
                    </span>
                  </button>
                </div>
                <!-- VERBATIM: `purchaseQuantity` is a server string, shown with
                     its own unit and never parsed. -->
                <strong class="qty">{{ item.purchaseQuantity }} {{ item.unit }}</strong>
              </div>
            </div>
          </template>
        </template>

        <!-- Everything already covered by stock -->
        <div v-else-if="!atHomeRows.length" class="card state-card">
          <p class="state-body">{{ copy.allCovered }}</p>
        </div>

        <!-- ============================================================== *
         * Already at home - Screen 44
         * ============================================================== -->
        <template v-if="atHomeSections.length">
          <div class="section-head">
            <h2>{{ copy.atHomeHeading }}</h2>
          </div>

          <template v-for="section in atHomeSections" :key="`home-${section.category}`">
            <div class="section-head category">
              <h2>{{ section.label }}</h2>
            </div>
            <div class="card list">
              <div
                v-for="item in section.items"
                :key="item.id"
                class="lineitem row covered"
              >
                <div class="left">
                  <button
                    type="button"
                    class="rowbody"
                    :aria-label="format(copy.openItem, { name: item.ingredientName })"
                    @click="openDetail(item)"
                  >
                    <h3>{{ item.ingredientName }}</h3>
                    <p class="sub">{{ coveredLine(item) }}</p>
                  </button>
                </div>
                <span class="badge ghost">{{ copy.coveredByStock }}</span>
              </div>
            </div>
          </template>
        </template>

        <!-- ============================================================== *
         * Bought / removed - Screen 47's "Bought" section
         * ============================================================== -->
        <template v-if="doneRows.length">
          <div class="section-head">
            <h2>{{ copy.boughtHeading }}</h2>
          </div>
          <div class="card list">
            <div
              v-for="item in doneRows"
              :key="item.id"
              class="lineitem row"
              :class="{ 'is-cancelled': item.state === 'CANCELLED' }"
            >
              <div class="left">
                <span class="iconbox" :class="item.state === 'CANCELLED' ? 'warm' : ''">
                  <AppIcon :name="item.state === 'CANCELLED' ? 'warning-circle' : 'check'" />
                </span>
                <div>
                  <h3>{{ item.ingredientName }}</h3>
                  <p class="sub">{{ categoryLabel(item) }}</p>
                </div>
              </div>
              <div class="rowend">
                <!-- The amount is shown here too: Screen 120's "groceries added"
                     list pairs every name with what was actually bought. -->
                <strong class="qty">{{ doneQuantity(item) }}</strong>
                <span class="badge" :class="item.state === 'CANCELLED' ? 'warm' : 'strong'">
                  {{ stateLabel(item) }}
                </span>
                <!-- Ticking is reversible: the same PUT that set PURCHASED sets
                     it back to PENDING, and the row returns to "To buy". -->
                <button
                  v-if="item.state === 'PURCHASED'"
                  type="button"
                  class="mini"
                  :aria-label="format(copy.markNotBought, { name: item.ingredientName })"
                  :title="copy.markNotBought"
                  @click="toggleChecked(item)"
                >
                  <svg class="ph ph-arrow-u-up-left" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <path d="M8 6 4 10l4 4" />
                    <path d="M4 10h9.5a5 5 0 0 1 0 10H9" />
                  </svg>
                </button>
              </div>
            </div>
          </div>
        </template>

        <!-- ============================================================== *
         * Actions. `Confirm purchases` opens Screen 47; `Add item` opens 46;
         * `Update list` opens 48.
         * ============================================================== -->
        <div class="footer-bar">
          <button
            type="button"
            class="action full"
            :disabled="!checkedRows.length"
            @click="openConfirm"
          >
            <AppIcon name="check" />
            {{ copy.confirmPurchases }}
          </button>
          <div class="footer-split">
            <button type="button" class="action outline" @click="openAdd">
              <AppIcon name="plus" />
              {{ copy.addItem }}
            </button>
            <button
              type="button"
              class="action outline"
              :disabled="shopping.reconciling"
              @click="openChanged"
            >
              <span v-if="shopping.reconciling" class="spinner" aria-hidden="true"></span>
              <AppIcon v-else name="arrow-clockwise" />
              {{ copy.refreshList }}
            </button>
          </div>
          <p class="small">{{ copy.menuChangedHint }}</p>
        </div>
      </template>

      <!-- ================================================================== *
       * Screen 47 - confirm purchases: actual amounts + optional expiry
       * ================================================================== -->
      <div v-if="confirmOpen" class="overlay">
        <div class="sheetoverlay" @click="closeConfirm"></div>
        <div class="dialog-layer">
          <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="purchase-title">
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="basket" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeConfirm">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="purchase-title">{{ copy.confirmTitle }}</h2>
              <p>{{ copy.confirmSubtitle }}</p>
            </div>

            <p v-if="!checkedRows.length" class="sub">{{ copy.nothingToConfirm }}</p>

            <div v-else class="stack">
              <div class="card list compact">
                <div
                  v-for="(row, index) in purchaseDraft"
                  :key="row.id"
                  class="lineitem row compact purchase-row"
                >
                  <div class="purchase-label">
                    <h3>{{ row.ingredientName }}</h3>
                    <p class="sub">{{ row.unit }}</p>
                  </div>
                  <div class="qty-box">
                    <label class="sr-only" :for="`buy-qty-${index}`">{{ copy.actualQuantity }}</label>
                    <input
                      :id="`buy-qty-${index}`"
                      v-model="row.actualQuantity"
                      class="input qty-input"
                      type="text"
                      inputmode="decimal"
                      autocomplete="off"
                    />
                    <span class="qty-unit">{{ row.unit }}</span>
                  </div>
                </div>
              </div>

              <!-- One shared expiry for the whole confirmation. Blank is legal:
                   the server then uses today + 7 and reports the date it used
                   (ruling F-c), which the hint states up front. -->
              <div class="field">
                <label class="fieldlabel" for="purchase-expiry">
                  {{ copy.expiryLabel }} ({{ copy.optional }})
                </label>
                <input
                  id="purchase-expiry"
                  v-model="purchaseExpiry"
                  class="input"
                  type="date"
                />
                <p class="fieldnote">{{ expiryHint }}</p>
              </div>

              <div class="info">
                <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0" />
                  <path d="M12 11v5.4" />
                  <path d="M12 7.6h.01" />
                </svg>
                <span>{{ copy.purchaseHint }}</span>
              </div>

              <div class="dialog-actions">
                <button type="button" class="action outline" :disabled="purchasing" @click="closeConfirm">
                  {{ copy.cancel }}
                </button>
                <button type="button" class="action" :disabled="purchasing" @click="confirmPurchases">
                  <span v-if="purchasing" class="spinner" aria-hidden="true"></span>
                  {{ purchasing ? copy.addingToInventory : copy.addToInventory }}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- ================================================================== *
       * Screen 46 - add item drawer (manual rows)
       * ================================================================== -->
      <div v-if="addOpen" class="overlay">
        <div class="sheetoverlay" @click="closeAdd"></div>
        <div class="dialog-layer">
          <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="add-title">
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="plus" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeAdd">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="add-title">{{ copy.addTitle }}</h2>
              <p>{{ copy.addSubtitle }}</p>
            </div>
            <div class="stack">
              <div class="field">
                <label class="fieldlabel" for="add-ingredient">{{ copy.item }}</label>
                <select id="add-ingredient" v-model="addForm.ingredientId" class="input">
                  <option value="">{{ copy.chooseIngredient }}</option>
                  <option v-for="ing in ingredientOptions" :key="ing.id" :value="ing.id">
                    {{ ing.name }}
                  </option>
                </select>
              </div>
              <div class="fieldgrid">
                <div class="field">
                  <label class="fieldlabel" for="add-qty">{{ copy.actualQuantity }}</label>
                  <input
                    id="add-qty"
                    v-model="addForm.quantity"
                    class="input"
                    type="text"
                    inputmode="decimal"
                    autocomplete="off"
                  />
                </div>
                <div class="field">
                  <label class="fieldlabel" for="add-unit">{{ copy.unitLabel }}</label>
                  <select id="add-unit" v-model="addForm.unit" class="input">
                    <option v-for="unit in unitOptions" :key="unit" :value="unit">{{ unit }}</option>
                  </select>
                </div>
              </div>
              <div class="field">
                <label class="fieldlabel" for="add-note">
                  {{ copy.noteLabel }} ({{ copy.optional }})
                </label>
                <input
                  id="add-note"
                  v-model="addForm.note"
                  class="input"
                  type="text"
                  :placeholder="copy.notePlaceholder"
                />
              </div>
              <p v-if="addError" class="fieldnote">{{ addError }}</p>
              <button type="button" class="action full" :disabled="adding" @click="submitAdd">
                <span v-if="adding" class="spinner" aria-hidden="true"></span>
                <AppIcon v-else name="plus" />
                {{ copy.addToList }}
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- ================================================================== *
       * Screen 48 - reconciliation dialog: the server's own delta
       * ================================================================== -->
      <div v-if="changedOpen" class="overlay">
        <div class="sheetoverlay" @click="closeChanged"></div>
        <div class="dialog-layer">
          <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="changed-title">
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="arrow-clockwise" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeChanged">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="changed-title">{{ copy.menuChanged }}</h2>
              <p>{{ copy.menuChangedBody }}</p>
            </div>
            <div class="stack">
              <div class="info">
                <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0" />
                  <path d="M12 11v5.4" />
                  <path d="M12 7.6h.01" />
                </svg>
                <span>{{ copy.menuChangedHint }}</span>
              </div>

              <!-- The delta is the SERVER's `changed` object, printed as four
                   counts. Never derived from comparing two local snapshots. -->
              <div v-if="lastChanged" class="card list compact">
                <div v-if="!deltaTotal" class="lineitem row compact">
                  <div>
                    <h3>{{ copy.changedNone }}</h3>
                  </div>
                </div>
                <template v-else>
                  <div v-if="lastChanged.updated" class="lineitem row compact">
                    <div class="left">
                      <span class="iconbox"><AppIcon name="arrow-clockwise" /></span>
                      <div><h3>{{ format(copy.changedUpdated, { count: lastChanged.updated }) }}</h3></div>
                    </div>
                  </div>
                  <div v-if="lastChanged.added" class="lineitem row compact">
                    <div class="left">
                      <span class="iconbox"><AppIcon name="plus" /></span>
                      <div><h3>{{ format(copy.changedAdded, { count: lastChanged.added }) }}</h3></div>
                    </div>
                  </div>
                  <div v-if="lastChanged.cancelled" class="lineitem row compact">
                    <div class="left">
                      <span class="iconbox warm"><AppIcon name="warning-circle" /></span>
                      <div><h3>{{ format(copy.changedCancelled, { count: lastChanged.cancelled }) }}</h3></div>
                    </div>
                  </div>
                  <div v-if="lastChanged.untouched" class="lineitem row compact">
                    <div class="left">
                      <span class="iconbox"><AppIcon name="check" /></span>
                      <div><h3>{{ format(copy.changedUntouched, { count: lastChanged.untouched }) }}</h3></div>
                    </div>
                  </div>
                </template>
              </div>

              <div class="dialog-actions">
                <button type="button" class="action outline" :disabled="shopping.reconciling" @click="closeChanged">
                  {{ copy.close }}
                </button>
                <button
                  type="button"
                  class="action"
                  :disabled="shopping.reconciling || !cycleId"
                  @click="runReconcile"
                >
                  <span v-if="shopping.reconciling" class="spinner" aria-hidden="true"></span>
                  {{ shopping.reconciling ? copy.refreshing : copy.refreshList }}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- ================================================================== *
       * Screen 45 - single item: three columns + allocations
       * ================================================================== -->
      <div v-if="detailItem" class="overlay">
        <div class="sheetoverlay" @click="closeDetail"></div>
        <div class="dialog-layer">
          <div class="dialog detail-dialog" role="dialog" aria-modal="true" aria-labelledby="detail-title">
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="basket" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeDetail">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="detail-title">{{ detailItem.ingredientName }}</h2>
              <p>{{ categoryLabel(detailItem) }}</p>
            </div>

            <div class="stack">
              <!-- The three columns of Screen 45. Every figure is the server's
                   own field, printed with the row's unit. -->
              <div class="stat-grid">
                <div class="stat">
                  <div class="metric">{{ detailItem.requiredQuantity }} {{ detailItem.unit }}</div>
                  <div class="small">{{ copy.detailNeeds }}</div>
                </div>
                <div class="stat">
                  <div class="metric">{{ detailItem.allocatedQuantity }} {{ detailItem.unit }}</div>
                  <div class="small">{{ copy.detailInFridge }}</div>
                </div>
                <div class="stat">
                  <div class="metric">{{ detailItem.purchaseQuantity }} {{ detailItem.unit }}</div>
                  <div class="small">{{ copy.detailStillToBuy }}</div>
                </div>
              </div>

              <div v-if="detailItem.unitNeedsConfirm" class="info warm">
                <AppIcon name="warning-circle" />
                <span>{{ copy.unitConfirmHint }}</span>
              </div>

              <div class="section-head tight">
                <h2>{{ copy.stockUsedInPlan }}</h2>
              </div>

              <!-- Allocations explain WHY the purchased amount is what it is:
                   each row is a batch that was reserved, with the use-by date
                   snapshotted at calculation time (01 section2.9 F-c). -->
              <div v-if="detailAllocations.length" class="card list compact">
                <div
                  v-for="allocation in detailAllocations"
                  :key="allocation.batchId"
                  class="lineitem row compact"
                >
                  <div class="left">
                    <span class="iconbox">
                      <AppIcon name="snowflake" />
                    </span>
                    <div>
                      <h3>
                        {{ format(copy.reservedQuantity, { quantity: allocation.quantity, unit: detailItem.unit }) }}
                      </h3>
                      <p class="sub">{{ format(copy.allocationUseBy, { date: allocation.expiryDate }) }}</p>
                    </div>
                  </div>
                  <span class="badge">{{ copy.reserved }}</span>
                </div>
              </div>
              <div v-else class="info">
                <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0" />
                  <path d="M12 11v5.4" />
                  <path d="M12 7.6h.01" />
                </svg>
                <span>{{ copy.noAllocations }}</span>
              </div>

              <div class="field">
                <label class="fieldlabel" for="detail-qty">{{ copy.buyQuantity }}</label>
                <div class="input-with-unit">
                  <input
                    id="detail-qty"
                    v-model="detailQuantity"
                    class="input"
                    type="text"
                    inputmode="decimal"
                    autocomplete="off"
                  />
                  <span class="qty-unit">{{ detailItem.unit }}</span>
                </div>
              </div>
              <div class="field">
                <label class="fieldlabel" for="detail-note">
                  {{ copy.noteLabel }} ({{ copy.optional }})
                </label>
                <input
                  id="detail-note"
                  v-model="detailNote"
                  class="input"
                  type="text"
                  :placeholder="copy.notePlaceholder"
                />
              </div>

              <div class="dialog-actions">
                <button
                  type="button"
                  class="action outline"
                  :disabled="savingDetail"
                  @click="closeDetail"
                >
                  {{ copy.close }}
                </button>
                <button
                  type="button"
                  class="action"
                  :disabled="savingDetail || !canEditDetail"
                  @click="saveDetail"
                >
                  <span v-if="savingDetail" class="spinner" aria-hidden="true"></span>
                  {{ copy.saveItem }}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="toast" class="toast" :class="{ error: toastIsError }" role="status" aria-live="polite">
        {{ toast }}
      </div>
    </div>
  </AppShell>
</template>

<script setup>
/**
 * UI09 logic. The shopping store owns the list and every write; the meal API is
 * used read-only to resolve the cycle id that the reconciliation endpoint needs.
 */

import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { t, format, enumLabels } from '../i18n/en.js'
import { IngredientCategoryList, PurchaseState, Units } from '../constants/enums.js'
import { useShoppingStore } from '../stores/shopping.js'
import { useMealStore } from '../stores/meal.js'
import * as recipeApi from '../api/recipe.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

const copy = {
  ...t.shopping,
  close: t.common.close,
  cancel: t.common.cancel,
  retry: t.common.retry,
  optional: t.common.optional,
  generate: t.shopping.generate,
  unitLabel: t.shopping.unitLabel,
  purchaseHint: t.shopping.purchaseHint,
  planFirst: t.shopping.planFirst,
  genericError: t.error.generic,
  unitConfirm: t.shopping.unitConfirm,
  unknownCategory: t.common.unknown,
}

const route = useRoute()
const shopping = useShoppingStore()
const meal = useMealStore()

/* ------------------------------------------------------------------ *
 * Load
 * ------------------------------------------------------------------ */

const loading = ref(false)
const loadError = ref(null)

/**
 * The menu behind this list.
 *
 * It lives in the MEAL STORE rather than a local ref on purpose: the subtitle
 * names its dishes and `POST /decisions/{id}/menu-changed` is keyed by its
 * `cycleId`, so both survive a dialog being opened and closed. It also means the
 * data is shared with UI08 instead of being fetched twice for the same menu.
 */
const menu = computed(() => meal.currentMenu)

const menuId = computed(() => String(route.query.menuId ?? '') || shopping.menuId || '')

/**
 * `POST /decisions/{id}/menu-changed` is keyed by the CYCLE id, which lives on
 * the menu (`menu.cycleId`); the list only carries `menuId`. Without the menu the
 * refresh button reports why instead of sending a guessed id.
 */
const cycleId = computed(() => menu.value?.cycleId ?? '')

/**
 * The menu this page should act on: an explicit `?menuId=`, the list's own
 * `menuId`, or the newest confirmed menu. Without the last term a list-less
 * household (the generate case) would never get the "Generate list" action,
 * because a missing list carries no `menuId` of its own.
 */
const currentMenuId = computed(() => menuId.value || menu.value?.id || '')

/** Dish names for the subtitle - server data, joined for display only. */
const menuLine = computed(() => {
  const names = (menu.value?.meals ?? []).map((m) => m.recipeName).filter(Boolean)
  return names.length ? names.join(' + ') : ''
})

async function load() {
  loading.value = true
  loadError.value = null
  try {
    await shopping.load(menuId.value ? { menuId: menuId.value } : {})
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }

  await loadMenuQuietly()
}

/**
 * Resolve the menu for the subtitle and the cycle id.
 *
 * Two attempts: by the list's own `menuId`, then `/menus/current` (the "no list
 * yet" case, where the user may still want to generate one). A failure is
 * cosmetic and must not turn the list into an error page.
 */
async function loadMenuQuietly() {
  const id = shopping.menuId || menuId.value
  try {
    if (id) await meal.loadMenu(id)
    else await meal.loadCurrent()
  } catch {
    /* cosmetic: the list is still usable without the subtitle */
  }
}

const phase = computed(() => {
  if (loading.value || shopping.loading) return 'loading'
  // The SAME failure class can sit in either slot: `load()` records one locally,
  // and a previously rejected store action leaves the other behind.
  if (!shopping.list && (loadError.value || shopping.error)) return 'error'
  if (!shopping.list) return 'empty'
  return 'ready'
})

const errorMessage = computed(
  () => loadError.value?.message || shopping.error?.message || copy.genericError,
)

/* ------------------------------------------------------------------ *
 * Grouping (Screens 44 / 115)
 * ------------------------------------------------------------------ */

const toBuyRows = computed(() => shopping.toBuyItems)
const atHomeRows = computed(() => shopping.atHomeItems)
const doneRows = computed(() => [...shopping.purchasedItems, ...shopping.cancelledItems])

const confirmRows = computed(() => shopping.needsUnitConfirm)

/**
 * Group rows into category sections.
 *
 * ORDER COMES FROM THE SERVER: when `groupedByCategory` is present its key order
 * is used, because that is the order the server chose for the list. The local
 * enum order is the fallback for a flat payload, and any category that appears in
 * the rows but not in the server's map is appended so nothing is dropped.
 *
 * @param {object[]} rows
 */
function sectionsOf(rows) {
  const byCategory = {}
  for (const row of rows) {
    const key = row.category || 'OTHER'
    if (!byCategory[key]) byCategory[key] = []
    byCategory[key].push(row)
  }

  const serverOrder = Object.keys(shopping.grouped ?? {})
  const present = Object.keys(byCategory)
  const ordered = [
    ...serverOrder.filter((category) => present.includes(category)),
    ...IngredientCategoryList.filter((c) => present.includes(c) && !serverOrder.includes(c)),
    ...present.filter((c) => !serverOrder.includes(c) && !IngredientCategoryList.includes(c)),
  ]

  return ordered.map((category) => ({
    category,
    label: enumLabels.ingredientCategory[category] || category,
    items: byCategory[category],
  }))
}

const toBuySections = computed(() => sectionsOf(toBuyRows.value))
const atHomeSections = computed(() => sectionsOf(atHomeRows.value))

function categoryLabel(item) {
  return enumLabels.ingredientCategory[item?.category] || copy.unknownCategory
}

/** "From the batch due 2026-12-04" - the allocation's own use-by snapshot. */
function coveredLine(item) {
  const allocations = item?.allocations ?? []
  if (!allocations.length) return copy.coveredByStock
  return format(copy.allocationUseBy, { date: allocations[0].expiryDate })
}

function stateLabel(item) {
  return enumLabels.purchaseState[item?.state] || ''
}

/**
 * The amount to print on a bought row.
 *
 * `actualQuantity` is what was really bought (F06 writes it back); before that,
 * the recommended `purchaseQuantity` is the only number the server has given us.
 * Neither is recomputed - it is a choice between two server fields.
 */
function doneQuantity(item) {
  const quantity = item?.actualQuantity ?? item?.purchaseQuantity
  return quantity ? `${quantity} ${item.unit}` : ''
}

const summaryLine = computed(() => {
  const count = toBuyRows.value.length
  if (!count) return copy.itemsToBuyNone
  return count === 1 ? copy.itemsToBuyOne : format(copy.itemsToBuy, { count })
})

/* ------------------------------------------------------------------ *
 * Selection  ("I picked this up in the shop")
 * ------------------------------------------------------------------ */

/**
 * The tick IS the row's `state`, held by the server.
 *
 * Ticking sends `PUT /shopping-lists/items/{id} { state: 'PURCHASED' }`, which is
 * the contract's "bought in the shop" flag and explicitly creates NO batch
 * (02 sectionF). Unticking sends `state: 'PENDING'` and puts the row back on the
 * list. Because the flag lives on the server, a reload or a second device sees
 * the same ticks - a purely local checkbox would lose them.
 *
 * The row then moves to the "Bought" section, exactly as Screen 47 shows it, and
 * that section is where it can be moved back.
 *
 * ⚠ CONTRACT TENSION (reported to the contract owner): `/purchase` asserts
 * `item.state == PENDING` and answers 40931 otherwise, yet stocking is exactly
 * what you do to a ticked (hence PURCHASED) row. `reopenForStocking()` below
 * resolves it by returning the row to PENDING for the single request that needs
 * it, and never touching a row that was bought on an earlier visit.
 */
const purchasing = ref(false)

/**
 * Rows ticked in THIS session - the ones "Confirm purchases" will stock.
 *
 * Why not simply "every PURCHASED row": `ShoppingItem` has no "already stocked"
 * flag. A row bought on a previous visit is also `PURCHASED`, so treating the
 * whole set as ticked would re-stock those rows and create duplicate batches the
 * next time somebody opened the page. A session-local set keeps the write precise;
 * the durable part (the `state`) still lives on the server, so the row stays in
 * the "Bought" section across reloads. (Reported as a contract gap.)
 */
const tickedNow = ref([])

/** Rows shown in the "Bought" section: everything the server reports as bought. */
const checkedRows = computed(() =>
  shopping.purchasedItems.filter((row) => tickedNow.value.includes(row.id)),
)

function isChecked(itemId) {
  return tickedNow.value.includes(itemId)
}

/**
 * Toggle the tick for one row.
 *
 * The write goes out FIRST and the local list is only updated afterwards, so a
 * rejection cannot leave a checkbox showing a state the server does not hold.
 * `setBought` replaces the row with the response item.
 *
 * @param {object} item
 */
async function toggleChecked(item) {
  const nextChecked = !isChecked(item.id)
  try {
    await shopping.setBought(item.id, nextChecked)
    if (nextChecked) {
      if (!tickedNow.value.includes(item.id)) tickedNow.value.push(item.id)
    } else {
      tickedNow.value = tickedNow.value.filter((id) => id !== item.id)
    }
  } catch (e) {
    showToast(e?.message || copy.saveFailed, true)
  }
}

/* ------------------------------------------------------------------ *
 * Confirm purchases (Screen 47 / F06)
 * ------------------------------------------------------------------ */

const confirmOpen = ref(false)
const purchaseExpiry = ref('')
/** `{ id, ingredientName, unit, actualQuantity }` per ticked row. */
const purchaseDraft = ref([])

const expiryHint = computed(() =>
  format(copy.expiryOptionalHint, { date: defaultExpiryDate() }),
)

/**
 * The date the server will use when the field is left blank: today + 7
 * (ruling F-c, `04 section13.1`). This is a HINT only - the authoritative date is
 * `batch.expiryDate` in the response, and that is what the toast reports.
 */
function defaultExpiryDate() {
  const date = new Date(Date.now() + 7 * 86400000)
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/** Today as YYYY-MM-DD, for the "cannot be in the past" guard (40006). */
function todayDate() {
  const date = new Date()
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function openConfirm() {
  if (!checkedRows.value.length) return
  // Pre-fill each row with the SERVER's recommended amount, editable.
  purchaseDraft.value = checkedRows.value.map((row) => ({
    id: row.id,
    ingredientName: row.ingredientName,
    unit: row.unit,
    actualQuantity: row.purchaseQuantity,
  }))
  purchaseExpiry.value = ''
  confirmOpen.value = true
}

function closeConfirm() {
  if (purchasing.value) return
  confirmOpen.value = false
}

/**
 * Return a ticked row to PENDING so `/purchase` will accept it.
 *
 * `PUT .../purchase` refuses any row that is not PENDING (40931), but ticking the
 * row set it to PURCHASED. Stocking therefore has to reopen the row first. The
 * alternative - leaving the tick local - would mean the check the user sees is
 * not the state the server holds, and a reload would silently untick everything.
 *
 * @param {string} itemId
 */
async function reopenForStocking(itemId) {
  const row = shopping.items.find((item) => item.id === itemId)
  if (!row || row.state === PurchaseState.PENDING) return
  await shopping.updateItem(itemId, { state: PurchaseState.PENDING })
}

/**
 * Stock every ticked row.
 *
 * One `POST /purchase` per row, sequentially: the operation is idempotent per
 * item (strategy A), so a partial failure leaves the already-confirmed rows
 * correctly purchased and the rest ticked - the user can retry without
 * double-stocking anything.
 */
async function confirmPurchases() {
  if (purchasing.value) return

  const expiry = String(purchaseExpiry.value ?? '').trim()
  if (expiry && expiry < todayDate()) {
    showToast(copy.expiryInPast, true)
    return
  }

  purchasing.value = true
  let lastExpiry = ''
  let failures = 0
  try {
    for (const row of purchaseDraft.value) {
      const actual = String(row.actualQuantity ?? '').trim()
      try {
        await reopenForStocking(row.id)
        const result = await shopping.purchase(row.id, {
          actualQuantity: actual || undefined,
          expiryDate: expiry || undefined,
        })
        if (result?.batch?.expiryDate) lastExpiry = result.batch.expiryDate
      } catch (e) {
        failures += 1
        // Surface the first failure; keep going so one bad row does not block
        // the rest of a shopping trip.
        showToast(e?.message || copy.purchaseFailed, true)
      }
    }

    if (!failures) {
      if (lastExpiry) showToast(format(copy.purchasedToastWithExpiry, { date: lastExpiry }))
      else showToast(copy.purchasedToast)
    }

    confirmOpen.value = false
    // The rows' state and the totals are now the server's business.
    await reloadQuietly()
  } finally {
    purchasing.value = false
  }
}

async function reloadQuietly() {
  try {
    await shopping.load(menuId.value ? { menuId: menuId.value } : {})
  } catch {
    /* the toast already told the user what happened */
  }
}

/* ------------------------------------------------------------------ *
 * Add item (Screen 46)
 * ------------------------------------------------------------------ */

const addOpen = ref(false)
const adding = ref(false)
const addError = ref('')
const ingredientOptions = ref([])
const unitOptions = Units
const addForm = reactive({ ingredientId: '', quantity: '', unit: 'pc', note: '' })

const hasMenu = computed(() => Boolean(menu.value?.id))

async function openAdd() {
  addOpen.value = true
  addError.value = ''
  addForm.ingredientId = ''
  addForm.quantity = ''
  addForm.unit = 'pc'
  addForm.note = ''
  if (!ingredientOptions.value.length) {
    try {
      // Master data (contract 02 sectionD). `addItem` needs a real ingredientId.
      const data = await recipeApi.listIngredients({ page: 1, size: 200 })
      ingredientOptions.value = data.items ?? []
    } catch {
      ingredientOptions.value = []
    }
  }
}

function closeAdd() {
  if (adding.value) return
  addOpen.value = false
}

async function submitAdd() {
  if (!addForm.ingredientId) {
    addError.value = copy.addIngredientRequired
    return
  }
  const quantity = String(addForm.quantity ?? '').trim()
  // A decimal STRING, validated as text: an optional sign-free decimal with at
  // least one non-zero digit. Nothing is parsed to a number, so the value the
  // server receives is exactly what the user typed.
  if (!/^[0-9]*[1-9][0-9]*(\.[0-9]+)?$|^0\.[0-9]*[1-9][0-9]*$/.test(quantity)) {
    addError.value = copy.addQuantityRequired
    return
  }
  addError.value = ''
  adding.value = true
  try {
    const ingredient = ingredientOptions.value.find((i) => i.id === addForm.ingredientId)
    await shopping.addItem({
      ingredientId: addForm.ingredientId,
      // Sent as the STRING the user typed - the server stores it verbatim.
      purchaseQuantity: quantity,
      unit: addForm.unit,
      category: ingredient?.category || 'OTHER',
      note: String(addForm.note ?? '').trim() || undefined,
    })
    addOpen.value = false
    showToast(copy.addedToast)
  } catch (e) {
    addError.value = e?.message || copy.addFailed
  } finally {
    adding.value = false
  }
}

/* ------------------------------------------------------------------ *
 * Reconciliation (Screen 48 / F07)
 * ------------------------------------------------------------------ */

const changedOpen = ref(false)
const lastChanged = computed(() => shopping.lastReconcile)
const deltaTotal = computed(() => {
  const delta = lastChanged.value
  if (!delta) return 0
  return (
    Number(delta.updated ?? 0) +
    Number(delta.added ?? 0) +
    Number(delta.cancelled ?? 0)
  )
})

function openChanged() {
  if (!cycleId.value) {
    showToast(copy.refreshUnavailable, true)
    return
  }
  changedOpen.value = true
}

function closeChanged() {
  if (shopping.reconciling) return
  changedOpen.value = false
}

/**
 * Run the reconciliation.
 *
 * `POST /decisions/{id}/menu-changed` (ruling F-d) recomputes the list from the
 * menu plus CURRENT stock and converges only the PENDING rows. The `changed`
 * delta it returns is what the dialog reports - the client does not diff two
 * snapshots to guess what happened.
 */
async function runReconcile() {
  if (!cycleId.value || shopping.reconciling) return
  try {
    await shopping.reconcile(cycleId.value, shopping.menuId || undefined)
    showToast(copy.refreshedToast)
  } catch (e) {
    showToast(e?.message || copy.generateFailed, true)
  }
}

/* ------------------------------------------------------------------ *
 * Item detail (Screen 45)
 * ------------------------------------------------------------------ */

/**
 * The open row is addressed by id, and the id can come from the URL.
 *
 * The prototype treats Screen 45 as its own screen, so `?item=si_03` makes it
 * linkable and survivable across a reload. Everything shown in the dialog is read
 * off the list row the store already holds; nothing is re-fetched.
 */
const detailId = ref(String(route.query.item ?? ''))
const detailQuantityDraft = ref(null)
const detailNoteDraft = ref(null)
const savingDetail = ref(false)

const detailItem = computed(() => {
  if (!detailId.value) return null
  return shopping.items.find((item) => item.id === detailId.value) ?? null
})

const detailAllocations = computed(() => detailItem.value?.allocations ?? [])

/**
 * Editable copies. Until the user types, they resolve to the SERVER's values, so
 * opening the dialog never shows an empty box for a quantity that exists.
 */
const detailQuantity = computed({
  get: () => detailQuantityDraft.value ?? detailItem.value?.purchaseQuantity ?? '',
  set: (value) => {
    detailQuantityDraft.value = value
  },
})

const detailNote = computed({
  get: () => detailNoteDraft.value ?? detailItem.value?.note ?? '',
  set: (value) => {
    detailNoteDraft.value = value
  },
})

/** A bought or removed row is history; only a pending row can be edited here. */
const canEditDetail = computed(() => detailItem.value?.state === PurchaseState.PENDING)

function openDetail(item) {
  detailQuantityDraft.value = null
  detailNoteDraft.value = null
  detailId.value = item.id
}

function closeDetail() {
  if (savingDetail.value) return
  detailId.value = ''
  detailQuantityDraft.value = null
  detailNoteDraft.value = null
}

/**
 * Save the row's own purchase quantity / note.
 *
 * `PUT /shopping-lists/items/{id}` never touches `requiredQuantity` or
 * `allocatedQuantity` (contract 02 sectionF): the user is overriding "how many I
 * will buy", not restating the recipe. The response's item replaces ours.
 */
async function saveDetail() {
  const item = detailItem.value
  if (!item || savingDetail.value) return
  savingDetail.value = true
  try {
    const body = {}
    const quantity = String(detailQuantity.value ?? '').trim()
    if (quantity && quantity !== item.purchaseQuantity) {
      body.purchaseQuantity = quantity
    }
    const note = String(detailNote.value ?? '').trim()
    if (note !== (item.note ?? '') && note) {
      body.note = note
    }
    if (Object.keys(body).length) await shopping.updateItem(item.id, body)
    closeDetail()
    showToast(copy.savedToast)
  } catch (e) {
    showToast(e?.message || copy.saveFailed, true)
  } finally {
    savingDetail.value = false
  }
}

/* ------------------------------------------------------------------ *
 * Generate list
 * ------------------------------------------------------------------ */

async function generateList() {
  const target = shopping.menuId || menu.value?.id || menuId.value
  if (!target) {
    showToast(copy.generateFailed, true)
    return
  }
  try {
    await shopping.generate(target)
    showToast(copy.generatedToast)
    await loadMenuQuietly()
  } catch (e) {
    showToast(e?.message || copy.generateFailed, true)
  }
}

/* ------------------------------------------------------------------ *
 * Toast
 * ------------------------------------------------------------------ */

const toast = ref('')
const toastIsError = ref(false)
let toastTimer = null

function showToast(message, isError = false) {
  if (!message) return
  toast.value = String(message)
  toastIsError.value = isError
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = null
  }, 3200)
}

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})

// Re-selecting a different menu on the same route must refetch.
watch(
  () => route.query.menuId,
  () => load(),
)

onMounted(load)
</script>

<style scoped>
/**
 * UI09 styles. Kept in the SFC because view authors may not touch
 * frontend/src/assets/styles/**. Every colour is a tokens.css variable; the
 * 690px / 375px breakpoints and the 44px touch floor are preserved.
 */
.shopping-view {
  width: 100%;
  padding-bottom: calc(96px + env(safe-area-inset-bottom, 0px));
}

.heading {
  margin: var(--space-18) 0 var(--space-13);
}

.heading h1 {
  font-family: var(--font-display);
  font-size: 43px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
}

.subtitle,
.small,
.state-body {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.subtitle {
  margin-top: var(--space-5);
}

.card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.card.tint {
  border-color: var(--line-tint);
  background: var(--mint);
}

.card.list {
  padding: 0 var(--space-14);
}

.card.list.compact {
  padding: 0 var(--space-13);
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-11);
}

.left {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.left h3 {
  font-size: 14px;
  font-weight: 800;
}

.left .sub {
  margin-top: var(--space-4);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
  margin: var(--space-18) 0 var(--space-9);
}

.section-head.category {
  margin: var(--space-13) 0 var(--space-6);
}

.section-head.tight {
  margin: 0 0 var(--space-7);
}

.section-head h2 {
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: var(--font-weight-display);
}

.section-head.category h2 {
  font-family: var(--font-body);
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.4px;
  text-transform: uppercase;
  color: var(--gold);
}

.stack {
  display: grid;
  gap: var(--space-9);
}

.lineitem {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-11);
  min-height: 57px;
  padding: var(--space-9) 0;
  border-bottom: 1px solid var(--line);
}

.lineitem.compact {
  min-height: 43px;
  padding: var(--space-7) 0;
}

.lineitem:last-child {
  border-bottom: 0;
}

/* A row the server flagged `unitNeedsConfirm` gets a visible left edge, so the
   warning is findable by scanning the list and not only by reading subtitles. */
.lineitem.flagged {
  border-left: 3px solid var(--rust);
  padding-left: var(--space-9);
  margin-left: calc(-1 * var(--space-9));
}

.lineitem.covered .sub {
  color: var(--muted);
}

.lineitem.is-cancelled {
  opacity: 0.6;
}

.rowend {
  display: flex;
  align-items: center;
  gap: var(--space-7);
  flex: none;
}

/* Icon-only row action. 38px visual, 44px hit area (contract 12 section3.1). */
.mini {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  flex: none;
  position: relative;
  border: 1px solid var(--line-outline);
  border-radius: var(--radius-tiny-button);
  background: var(--white);
  color: var(--muted);
  cursor: pointer;
}

.mini::after {
  content: '';
  position: absolute;
  inset: calc((var(--tap-min) - 34px) / -2);
}

.mini .ph {
  width: 16px;
  height: 16px;
}

.mini:hover:not(:disabled) {
  color: var(--green);
  background: var(--surface-hover-outline);
}

.mini:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

/* Checkbox (prototype .check). The box is 23px but the hit area is 44px. */
.check {
  display: grid;
  place-items: center;
  width: 23px;
  height: 23px;
  flex: 0 0 23px;
  position: relative;
  border: 1.5px solid var(--line-check);
  border-radius: var(--radius-check);
  background: var(--white);
  color: var(--white);
  cursor: pointer;
  padding: 0;
}

.check::after {
  content: '';
  position: absolute;
  inset: calc((var(--tap-min) - 23px) / -2);
}

.check svg,
.check .ph {
  width: 15px;
  height: 15px;
}

.check[aria-checked='true'] {
  background: var(--green);
  border-color: var(--green);
  color: var(--white);
}

.check:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

/* The row body is a button (opens Screen 45) that must look like text. */
.rowbody {
  display: grid;
  gap: var(--space-3);
  min-width: 0;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.rowbody:hover h3 {
  color: var(--green);
}

.unitflag {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  margin-top: var(--space-3);
  color: var(--rust);
  font-size: 10px;
  font-weight: 800;
}

.unitflag .ph {
  width: 12px;
  height: 12px;
}

.qty {
  font-family: var(--font-body);
  font-size: 13px;
  font-weight: 800;
  white-space: nowrap;
}

.iconbox {
  display: grid;
  place-items: center;
  width: 39px;
  height: 39px;
  flex: 0 0 39px;
  border-radius: var(--radius-iconbox);
  background: var(--mint);
  color: var(--green);
  font-size: 19px;
}

.iconbox.warm {
  background: var(--peach);
  color: var(--rust);
}

.badge {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  align-self: flex-start;
  padding: var(--space-5) var(--space-8);
  border-radius: var(--radius-badge);
  background: var(--mint);
  color: var(--green);
  font-size: 10px;
  font-weight: 800;
  white-space: nowrap;
}

.badge.strong {
  background: var(--lime);
  color: var(--green);
}

.badge.warm {
  background: var(--peach);
  color: var(--rust);
}

.badge.ghost {
  background: var(--surface-ghost);
  color: var(--muted);
}

.info {
  display: flex;
  align-items: flex-start;
  gap: var(--space-9);
  margin-top: var(--space-13);
  padding: var(--space-11) var(--space-13);
  border-radius: var(--radius-note);
  background: var(--mint);
  color: var(--green);
  font-size: 11px;
  font-weight: 700;
  line-height: 1.45;
}

.info .sub {
  margin-top: var(--space-3);
  color: inherit;
  opacity: 0.85;
}

.info.warm {
  background: var(--peach);
  color: var(--rust);
}

.info .ph {
  width: 16px;
  height: 16px;
  flex: none;
}

.field {
  display: grid;
  gap: var(--space-5);
}

.fieldlabel {
  color: var(--ink);
  font-size: 11px;
  font-weight: 800;
}

.fieldnote {
  color: var(--rust);
  font-size: 11px;
  font-weight: 750;
}

.fieldgrid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-9);
}

.input {
  width: 100%;
  min-height: var(--tap-min);
  padding: 0 var(--space-11);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-family: var(--font-body);
  font-size: 13px;
  font-weight: 650;
}

.input:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--space-8);
}

.stat {
  padding: var(--space-11) var(--space-9);
  border: 1px solid var(--line);
  border-radius: var(--radius-stat);
  background: var(--white);
}

.stat .metric {
  margin-bottom: var(--space-4);
  font-family: var(--font-display);
  font-size: 17px;
  font-weight: var(--font-weight-display);
  letter-spacing: var(--tracking-display);
}

.stat .small {
  font-size: 10px;
  text-transform: uppercase;
  letter-spacing: 0.3px;
}

.qty-box {
  display: flex;
  align-items: center;
  gap: var(--space-7);
  flex: 0 0 auto;
}

.qty-input {
  width: 84px;
  min-height: var(--tap-min);
  padding: 0 var(--space-9);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-family: var(--font-body);
  font-size: 13px;
  font-weight: 650;
  text-align: right;
}

.qty-input:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

.qty-unit {
  min-width: 30px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 750;
}

.input-with-unit {
  display: flex;
  align-items: center;
  gap: var(--space-9);
}

.purchase-row,
.purchase-label {
  min-width: 0;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

.action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-7);
  min-height: 46px;
  padding: 0 var(--space-18);
  border: 1px solid var(--green);
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-size: 13px;
  font-weight: 800;
  cursor: pointer;
  text-decoration: none;
  text-align: center;
}

.action.outline {
  border-color: var(--line-outline);
  background: var(--white);
  color: var(--ink);
}

.action.full {
  width: 100%;
}

.action:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.footer-bar {
  position: sticky;
  bottom: 0;
  z-index: var(--z-footer);
  display: grid;
  gap: var(--space-9);
  margin-top: var(--space-18);
  padding: var(--space-13) 0 var(--space-6);
  border-top: 1px solid var(--line);
  background: var(--paper);
}

.footer-split {
  display: flex;
  gap: var(--space-9);
}

.footer-split > * {
  flex: 1;
}

.footer-bar .small {
  text-align: center;
}

.state-card {
  text-align: center;
  display: grid;
  gap: var(--space-5);
}

.empty-art {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 84px;
  height: 84px;
  margin: 0 auto;
  border: 1px dashed var(--ring-empty-art);
  border-radius: var(--radius-empty-art);
  color: var(--ring-empty-art-alt);
}

.emptystate,
.errorstate {
  display: grid;
  gap: var(--space-13);
  justify-items: center;
  padding: var(--space-18) 0;
}

.skeleton-lead {
  display: flex;
  align-items: center;
  gap: var(--space-9);
  padding: var(--space-13) 0;
}

.skeleton-stack {
  display: grid;
  gap: var(--space-9);
}

.skeleton-card {
  padding: var(--space-18);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
}

.skeleton-bar {
  height: 12px;
  border-radius: var(--radius-badge);
  background: var(--surface-neutral);
}

.skeleton-bar.short {
  width: 40%;
  margin-top: var(--space-9);
}

.spinner {
  width: 16px;
  height: 16px;
  border: 2px solid var(--line-outline);
  border-top-color: currentColor;
  border-radius: var(--radius-full);
  animation: shopping-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
  border-top-color: var(--green);
}

@keyframes shopping-spin {
  to {
    transform: rotate(360deg);
  }
}

/* Dialog / overlay (Screens 45 / 46 / 47 / 48) */
.overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
}

.sheetoverlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-sheet);
}

.dialog-layer {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: grid;
  place-items: center;
  padding: var(--space-24);
}

.dialog {
  width: 100%;
  max-width: 420px;
  max-height: 88vh;
  overflow-y: auto;
  padding: var(--space-18);
  border-radius: var(--radius-dialog);
  background: var(--white);
  box-shadow: 0 20px 70px var(--shadow-dialog);
}

.detail-dialog {
  max-width: 460px;
}

.dialog-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-11);
}

.dialog-top .iconbox {
  width: 43px;
  height: 43px;
  border-radius: var(--radius-dialog-iconbox);
  font-size: 20px;
}

.close {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  min-width: var(--tap-min);
  min-height: var(--tap-min);
  position: relative;
  border: 1px solid var(--line-check);
  border-radius: var(--radius-full);
  background: var(--white);
  color: var(--ink);
  cursor: pointer;
}

.close::after {
  content: '';
  position: absolute;
  inset: calc((var(--tap-min) - 38px) / -2);
}

.dialog-heading {
  margin: var(--space-13) 0 var(--space-14);
}

.dialog-heading h2 {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: var(--font-weight-display);
}

.dialog-heading p {
  margin-top: var(--space-5);
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.dialog-actions {
  display: flex;
  gap: var(--space-9);
}

.dialog-actions > * {
  flex: 1;
}

.dialog-actions > *:last-child {
  flex: 1.6;
}

.toast {
  position: fixed;
  right: var(--space-20);
  bottom: var(--space-20);
  z-index: var(--z-toast);
  max-width: 320px;
  padding: var(--space-13) var(--space-18);
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-size: 12px;
  font-weight: 800;
  box-shadow: var(--shadow-toast);
}

.toast.error {
  background: var(--rust);
}

@media (max-width: 690px) {
  /* The shell renders a fixed bottom tab bar at this width (64px + iOS safe
     area, z-index 10). A 20px bottom offset puts the toast on top of it, so
     lift the toast clear of the bar - same geometry as .ml-toast in home.css. */
  .toast {
    right: 13px;
    bottom: calc(var(--mobile-nav-height) + env(safe-area-inset-bottom, 0px) + 13px);
    max-width: calc(100vw - 26px);
  }

  /* The fixed bottom tab bar (z-index 10) covers the bottom 64px + safe area.
     A sticky footer pinned to bottom:0 sits underneath it, so its action button
     centre is untappable. Lift the bar to rest just above the tabs. */
  .footer-bar {
    bottom: calc(var(--mobile-nav-height) + env(safe-area-inset-bottom, 0px));
  }

  .heading h1 {
    font-size: 36px;
  }

  .action {
    min-width: var(--tap-min);
  }

  .dialog {
    max-width: none;
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .lineitem {
    gap: var(--space-9);
  }

  .qty-input {
    width: 68px;
    font-size: 12px;
  }

  .stat .metric {
    font-size: 14px;
  }

  .footer-split {
    flex-direction: column;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
