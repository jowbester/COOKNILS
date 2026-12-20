<script lang="ts" module>
  import type { IconName } from './Icon.svelte'

  export interface MenuItem {
    label: string
    icon?: IconName
    danger?: boolean
    run: () => void
  }
</script>

<script lang="ts">
  // Überlaufmenü (⋮) oben rechts.
  import Icon from './Icon.svelte'

  let { items, icon = 'more', label = 'Mehr' }: { items: MenuItem[]; icon?: IconName; label?: string } = $props()
  let open = $state(false)
</script>

<svelte:window onclick={() => (open = false)} />

<div class="menu">
  <button
    class="icon-btn"
    aria-label={label}
    aria-expanded={open}
    onclick={(e) => {
      e.stopPropagation()
      open = !open
    }}><Icon name={icon} /></button
  >
  {#if open}
    <ul role="menu">
      {#each items as item (item.label)}
        <li>
          <button
            role="menuitem"
            class={{ danger: item.danger }}
            onclick={() => {
              open = false
              item.run()
            }}
          >
            {#if item.icon}<Icon name={item.icon} size={20} />{/if}
            {item.label}
          </button>
        </li>
      {/each}
    </ul>
  {/if}
</div>

<style>
  .menu {
    position: relative;
  }
  ul {
    position: absolute;
    right: 4px;
    top: 44px;
    z-index: 50;
    min-width: 210px;
    margin: 0;
    padding: 6px 0;
    list-style: none;
    border-radius: 8px;
    background: var(--surface-high);
    box-shadow: 0 6px 24px rgb(0 0 0 / 0.22);
  }
  li button {
    display: flex;
    align-items: center;
    gap: 12px;
    width: 100%;
    min-height: 46px;
    padding: 0 16px;
    text-align: left;
    color: var(--on-surface);
  }
  li button:active {
    background: var(--surface-variant);
  }
  li button.danger {
    color: var(--error);
  }
</style>
