# SellerDesk — UI Design System

The look and the rules of the frontend. A back-office tool used all day by sellers and their staff:
dense, calm, predictable. Reference points: Shopify Admin, Stripe Dashboard, Linear. Light content
area with a dark-navy sidebar; a dark theme uses the same tokens.

Status: introduced on branch `feature/ui-redesign` (2026-11-30). Code: tokens in
`frontend/src/index.css`, components in `frontend/src/components/ui`, shell in
`frontend/src/layouts`. Every component and state can be seen at `/design` (development builds only).

---

## 1. Audit of the old UI (before the redesign)

Counted on `main` at `56e1dd9` plus the Profit pages (191 source files, ~13,300 lines of TSX).

| Finding | Numbers | Why it matters |
|---------|---------|----------------|
| Raw palette classes everywhere | `slate` 995, `indigo` 200, `white` 147, `red` 97, `amber` 41, `emerald` 22, `violet` 2 | No single source of truth; a theme (dark mode) is impossible; each page picked its own shade of "muted". |
| Hex colors in code | 9 (chart colors in `analyticsRange.ts`, two charts) | Chart colors do not follow the theme. |
| Radius drift | `rounded-xl` 114, `rounded-lg` 55, `rounded` 38, `rounded-md` 21, `rounded-2xl` 2, `rounded-full` 39 | Cards, inputs and buttons each look slightly different. |
| Shadows mixed with borders | `shadow-sm` 15, `shadow-xl` 5, `shadow-lg` 1 | Some cards float, most do not. |
| Decorative effects | 2 purple gradients (dashboard hero, auth panel), 6 `backdrop-blur` bars, 1 image gradient | Generic template look; blur is costly on cheap phones. |
| Copy-pasted components | `ListSkeleton` ×10, `EmptyState` ×8, `StatusTabs` ×4, 8 `*StatusBadge` files with their own color maps, page headers written by hand on every page | Same thing, different markup; fixes have to be made 10 times. |
| Hand-drawn icons | 25 inline SVGs in `components/icons.tsx`, one `⚠` text glyph | Inconsistent stroke and size; no shared set. |
| Missing primitives | no Checkbox, Switch, Tabs, Dropdown/menu, Toast, Card, Table, Skeleton, EmptyState, ErrorState, Stat, PageHeader | Pages built them inline (9 raw checkboxes, role-tab button rows, ad-hoc tables). |
| Shell | flat nav list (13 items, no groups), no collapse, logout button always visible, no user menu, no breadcrumbs | Hard to scan as the product grows. |
| Fonts | browser default (system UI) | Bangla text (names, addresses) falls back to whatever the OS has. |

What was already good and is kept: semantic HTML, labels on every input, `aria-*` on dialogs and
tabs, screen-reader tables behind charts, loading/error/empty states on most lists, responsive
table → card lists on phones, money/date helpers.

---

## 2. Design principles

1. **Content first.** Data is the interface. Chrome (borders, backgrounds, icons) is quiet and
   consistent so numbers, names and statuses stand out.
2. **Dense but breathable.** 14px body text, 36px controls, 40px table rows; spacing on a 4px grid.
   Work screens show more rows, not bigger cards.
3. **One way to do each thing.** One button, one table, one status pill, one empty state. A page
   composes shared components; it never re-implements one.
4. **Color means something.** Blue = action / selection / focus. Green, amber, red = state. Everything
   else is neutral. Color is never the only signal (text, icon or shape always goes with it).
5. **Predictable layout.** Every page: page header (title, description, primary action on the right),
   then filters, then content. Destructive actions are never the primary button.
6. **Quiet motion.** Motion explains a change of state (a drawer opening), never decorates.
7. **Accessible by default.** WCAG 2.2 AA in both themes; visible focus; full keyboard use.

---

## 3. Anti-patterns (never)

- Purple, violet or rainbow gradients; any gradient used as decoration.
- Glassmorphism: `backdrop-blur`, translucent panels over content.
- Emoji or text glyphs (⚠, ✓, ✕) as icons. Icons come from **lucide-react only**.
- Oversized rounded cards (radius > 8px) and heavy drop shadows (`shadow-lg`/`shadow-xl` on cards).
- Decorative animation: bouncing, pulsing badges, parallax, animated counters. (Skeleton shimmer is
  the one allowed "always on" motion, and it stops under reduced motion.)
- Marketing layouts inside the app: hero banners, big illustrations, centered landing-page blocks.
- Raw palette classes (`bg-slate-100`, `text-indigo-600`, `#4f46e5`) in pages or features. Use tokens.
- A primary button for "Cancel", "Archive", "Delete"; more than one primary button in one view.
- Placeholder text as the only label; icon-only buttons without `aria-label`.
- Tables that overflow the phone screen without a card or scroll fallback.

---

## 4. Design tokens

Defined once as CSS variables in `frontend/src/index.css` (`:root` = light, `[data-theme="dark"]`
= dark) and mapped into Tailwind with `@theme inline`, so `bg-surface`, `text-fg-muted`,
`border-border` … switch with the theme at runtime. **Pages use only these names.**

### 4.1 Color (contrast measured, WCAG 2.2)

| Token (Tailwind name) | Light | Dark | Use | Contrast |
|-----------------------|-------|------|-----|----------|
| `canvas` | `#F6F7F9` | `#0E1729` | app background behind cards | |
| `surface` | `#FFFFFF` | `#141F35` | cards, tables, inputs, dialogs | |
| `surface-muted` | `#F9FAFB` | `#18243D` | table header, hover row, footer bars | |
| `surface-sunken` | `#F1F3F6` | `#1B2944` | segmented controls, skeletons, code | |
| `border` | `#E3E7ED` | `#26334D` | dividers, card borders (decorative) | |
| `border-strong` | `#8B95A7` | `#66748F` | input borders (UI component, needs 3:1) | 3.02 / 3.49 on surface |
| `fg` | `#111827` | `#E6EAF2` | primary text | 17.7 / 14.8 |
| `fg-muted` | `#4B5563` | `#A3AEC2` | secondary text, labels | 7.6 / 7.4 |
| `fg-subtle` | `#6B7280` | `#8A96AC` | hints, meta, placeholders | 4.8 / 5.5 (≥ 4.5 also on canvas) |
| `primary` | `#2A5FE6` | `#5B8CFF` | links, selection, icons in active state | 5.4 / 5.2 |
| `primary-solid` | `#2A5FE6` | `#2A5FE6` | primary button background (white text) | 5.4 |
| `primary-solid-hover` | `#2350C8` | `#3A6EF0` | | |
| `primary-soft` | `#EEF3FF` | `#16264A` | selected row, active tab background | primary text on it 4.9 / 4.6 |
| `focus` | `#2A5FE6` | `#7EA4FF` | focus ring (2px, offset 2px) | 5.4 / 7.4 |
| `success` / `-soft` / `-border` | `#067647` / `#ECFDF3` / `#ABEFC6` | `#47CD89` / `#0F2E22` / `#1F5A41` | delivered, active, saved | 5.4 on soft |
| `warning` / `-soft` / `-border` | `#B54708` / `#FFFAEB` / `#FEDF89` | `#FDB022` / `#33270C` / `#5E4614` | pending money, low stock, missing data | 5.2 on soft |
| `danger` / `-soft` / `-border` | `#B42318` / `#FEF3F2` / `#FECDCA` | `#F97066` / `#3A1715` / `#6B2A25` | errors, cancelled, destructive | 6.1 on soft |
| `danger-solid` | `#C8322A` | `#C8322A` | destructive button (white text) | 5.3 |
| `info` / `-soft` / `-border` | = primary / `#EEF3FF` / `#C7D7FE` | = primary / `#16264A` / `#2B4380` | neutral notices | |
| `sidebar` | `#0F1B33` | `#0A1324` | navy sidebar (both themes) | |
| `sidebar-hover` | `#16264A` | `#132140` | | |
| `sidebar-active` | `#1D3260` | `#1A2D57` | current page (+ 3px blue indicator) | white 12.5 |
| `sidebar-fg` / `sidebar-fg-muted` | `#C9D2E3` / `#8D9AB3` | same | nav labels / group headings | 11.3 / 6.1 |
| `sidebar-border` | `#1C2A45` | `#16233D` | | |
| `chart-1` … `chart-4` | `#2A5FE6`, `#0E7C6B`, `#B54708`, `#B42318` | `#5B8CFF`, `#2BB39A`, `#FDB022`, `#F97066` | chart series (validated ≥ 3:1 on surface) | |

Status colors (success/warning/danger) are reserved for state and always come with a text label
(`StatusPill`), never as a chart series color that means something else.

### 4.2 Typography

- **Inter Variable** (UI, numbers with `tabular-nums`) + **Noto Sans Bengali** (Bangla script), both
  self-hosted through `@fontsource` (no external font CDN: works offline, no tracking, same origin).
  Stack: `"Inter Variable", "Noto Sans Bengali", ui-sans-serif, system-ui, sans-serif`.
- Scale: page title 20/28 semibold · section title 15/22 semibold · body 14/20 · small 13/18 ·
  caption/meta 12/16 · stat value 24/32 semibold tabular.
- Weights: 400, 500 (labels, nav), 600 (titles, buttons). Nothing heavier than 600.

### 4.3 Spacing, size, radius, elevation

- 4px grid (Tailwind steps 1, 1.5, 2, 3, 4, 5, 6, 8). Page padding 16px (phone) / 24px (≥ sm) / 32px (≥ lg).
- Control height: 36px default (`h-9`), 32px small (`h-8`), 40px large (`h-10`, auth forms). Table row ≥ 40px.
- Radius: 4px (`rounded-sm`, pills inside tables, checkboxes), **6px** (`rounded-md`, buttons, inputs),
  **8px** (`rounded-lg`, cards, dialogs, dropdowns). `rounded-full` only for avatars and dots. Nothing larger.
- Elevation: cards use a 1px `border` and no shadow. Overlays (dialog, dropdown, toast, drawer) use
  `shadow-overlay`: `0 8px 24px rgb(16 24 40 / 0.12), 0 2px 6px rgb(16 24 40 / 0.06)`
  (dark: higher alpha on black). `shadow-xs` (`0 1px 2px rgb(16 24 40 / 0.05)`) for buttons and inputs only.
- Z-index: sticky header 30, sidebar drawer 40, dialog 50, toast 60.

### 4.4 Iconography

lucide-react only, 16px in controls/tables, 18px in the nav, stroke 1.75, `aria-hidden` (the
label carries the meaning). Imported through `components/icons.tsx`, which re-exports the lucide
icons the app uses under stable names, so swapping an icon is a one-line change.

---

## 5. App shell

```
┌────────────┬──────────────────────────────────────────────────────────┐
│ SellerDesk │ ☰  Orders / SD-1042            🔔   [Shop ▾] [RK ▾]      │  topbar 56px
│ Shop name  ├──────────────────────────────────────────────────────────┤
│            │  Title                                   [Secondary][Primary]
│ OVERVIEW   │  Description                                              │  PageHeader
│  Dashboard │  ─────────────────────────────────────────────────────── │
│  Analytics │  filters                                                  │
│  Profit    │  content (cards, tables)                                  │
│ SALES      │                                                           │
│  Orders …  │                                                           │
│ CATALOG …  │                                                           │
│ FINANCE …  │                                                           │
│ SHOP …     │                                                           │
│ [«] collapse                                                          │
└────────────┴──────────────────────────────────────────────────────────┘
```

- **Sidebar** (navy, 240px; collapsed 64px icons-only with tooltips via `title` + `aria-label`).
  Groups: *Overview* (Dashboard, Analytics, Profit), *Sales* (Orders, Shipments, Returns, Customers),
  *Catalog* (Products, Inventory), *Finance* (COD, Expenses), *Shop* (Staff, Settings). A group
  is hidden when the user has none of its items (same permission checks as before). Collapsed state
  is remembered per browser (`localStorage`, UI preference only).
- **Topbar** (56px, `surface`, bottom border, no blur): menu button (phones), breadcrumbs, notification
  bell, theme toggle, user menu (name, role, shop, "Log out"). The shop logo and name sit at the top
  of the sidebar.
- **Breadcrumbs**: derived from the route (`Orders / SD-1042`); a page can pass its own label.
- **PageHeader**: title (h1), optional description and back link, actions aligned right; wraps on phones.
- **Content width**: max 1280px, centered; forms max 768px.

---

## 6. Component inventory

All in `frontend/src/components/ui`. Every one is shown at `/design` in every state, in both themes.

| Component | Variants / props | States |
|-----------|------------------|--------|
| `Button` | `primary`, `secondary`, `ghost`, `danger`; sizes `sm`, `md`, `lg`; icon-only via `aria-label` | default, hover, active, focus-visible, disabled, loading |
| `TextField` / `Input` | label, hint, error, leading/trailing slot | default, focus, invalid, disabled, read-only |
| `MoneyInput`, `PasswordField`, `TextArea` | built on the field | same |
| `Select` | native select (best on phones) | same |
| `Checkbox` | label, description | unchecked, checked, indeterminate, focus, disabled |
| `Switch` | label, description (`role="switch"`) | off, on, focus, disabled |
| `FormField` | wraps any control with label / hint / error ids | |
| `Table` (`Table`, `THead`, `TBody`, `Tr`, `Th`, `Td`) | dense rows, numeric alignment, sticky header option, `ResponsiveTable` = table ≥ md, cards < md | hover row, selected row, empty (via `EmptyState`) |
| `Pagination` | page / total pages | first, middle, last, loading |
| `StatusPill` | tones `neutral`, `info`, `success`, `warning`, `danger`; leading dot | — |
| `Card` (`Card`, `CardHeader`, `CardBody`) | title, description, actions | |
| `Tabs` | underline tabs (`role="tablist"`), segmented control | selected, focus, with counts |
| `Dialog` (`Modal`, `ConfirmDialog`, `Drawer`) | sizes; danger confirm | open, busy (locked) |
| `Dropdown` / `Menu` | button-triggered menu (`role="menu"`), keyboard (arrows, Esc, Home/End) | open, item focus, destructive item |
| `Toast` | `success`, `error`, `info`; auto-dismiss 4s, pause on hover, `aria-live` | |
| `Skeleton` | line, block, table rows, stat cards | (shimmer off under reduced motion) |
| `EmptyState` | icon, title, text, action | |
| `ErrorState` | message, "Try again" | |
| `Alert` | `info`, `success`, `warning`, `error` | |
| `DateRangePicker` | presets + custom range | preset, custom open, invalid range |
| `StatCard` | label, value, hint, link, tone | loading |
| `PageHeader`, `Breadcrumbs`, `Spinner`, `Avatar` | | |

---

## 7. Motion

- Color, background, border, opacity: **150ms ease-out**. Dialogs, dropdowns, drawer: **200ms ease-out**
  (opacity + 4–8px translate). Nothing longer, no spring/bounce.
- `@media (prefers-reduced-motion: reduce)`: all transitions and animations become 0.01ms (global rule
  in `index.css`); skeletons are static.

---

## 8. Responsive rules

- Breakpoints: Tailwind defaults (`sm` 640, `md` 768, `lg` 1024, `xl` 1280).
- `< lg`: the sidebar becomes a left drawer (menu button in the topbar, Esc / backdrop / link click
  closes it, body scroll locked).
- Tables: `ResponsiveTable` shows a table from `md` and stacked cards below; wide tables that must
  stay tables (margins, settlement items) scroll horizontally inside their card, never the page.
- Page header actions wrap under the title on phones; primary action stays first.
- Sticky action bars (long forms) sit at the bottom of the viewport on phones, inline on desktop.
- Touch targets ≥ 36px; inputs 16px font on phones is not used (iOS zoom accepted for density) —
  except the login/register forms (`lg` size).

---

## 9. Theme

- Default: **light** content with the navy sidebar. Dark theme: the same tokens with dark values
  (`[data-theme="dark"]` on `<html>`).
- Toggle in the topbar (sun/moon). Choice stored in `localStorage` (`sellerdesk.theme`); applied by a
  tiny inline script in `index.html` before the first paint (no flash). UI preference only, never data.
- Charts read their colors from the tokens (`chart-1…4`, `fg-muted` for axes, `border` for grid).

---

## 10. Decisions log

| # | Decision | Why |
|---|----------|-----|
| 1 | Tailwind v4 `@theme inline` over CSS variables, semantic names (`surface`, `fg-muted`) | Runtime theme switch, no class duplication (`dark:`) in pages. |
| 2 | Primary `#2A5FE6` instead of exactly `#2F6BFF` | `#2F6BFF` gives white text exactly 4.50:1 (fails with rounding); `#2A5FE6` is the same hue at 5.42:1. `#2F6BFF`-ish `#5B8CFF` is the dark-theme primary text. |
| 3 | Fonts via `@fontsource` packages | Self-hosted, cached with the app's `/assets` rules, no Google Fonts request. |
| 4 | lucide-react behind `components/icons.tsx` | One set, stable names, tree-shaken. |
| 5 | Native `<select>` kept | Best on phones, accessible for free; styled to match inputs. |
| 6 | Toasts for success of quick actions only; errors stay inline next to what failed | Errors must stay visible until fixed. |
| 7 | `/design` route only when `import.meta.env.DEV` | Not shipped in production bundles. |
| 8 | No behavior changes: same API calls, routes, permission checks, query keys | Redesign is visual only; reviewed per page batch. |
| 9 | The Profit/Expense work (uncommitted on `main` when the redesign started) is the first commit of this branch | The redesign touches the same files; a clean base commit keeps every later commit reviewable. |
