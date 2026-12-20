<script lang="ts">
  import type { Snippet } from 'svelte'

  let {
    title,
    onclose,
    children,
    actions,
    header,
    wide = false,
  }: {
    title: string
    onclose: () => void
    children: Snippet
    actions?: Snippet
    header?: Snippet
    wide?: boolean
  } = $props()

  let dialog: HTMLDialogElement

  $effect(() => {
    dialog.showModal()
    return () => dialog.close()
  })
</script>

<dialog
  bind:this={dialog}
  class={{ wide }}
  oncancel={(e) => {
    e.preventDefault()
    onclose()
  }}
  onclick={(e) => {
    if (e.target === dialog) onclose()
  }}
>
  <div class="inner">
    <div class="head">
      <h2>{title}</h2>
      {@render header?.()}
    </div>
    <div class="body">{@render children()}</div>
    {#if actions}<div class="actions">{@render actions()}</div>{/if}
  </div>
</dialog>

<style>
  dialog {
    border: none;
    padding: 0;
    border-radius: 24px;
    background: var(--surface-high);
    color: var(--on-surface);
    width: min(92vw, 440px);
    max-height: min(86vh, 760px);
    box-shadow: 0 12px 48px rgb(0 0 0 / 0.25);
  }
  dialog.wide {
    width: min(94vw, 640px);
  }
  dialog::backdrop {
    background: rgb(0 0 0 / 0.4);
  }
  .inner {
    display: flex;
    flex-direction: column;
    max-height: inherit;
  }
  .head {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 20px 20px 8px 24px;
  }
  h2 {
    flex: 1;
    margin: 0;
    font-size: 1.3rem;
    font-weight: 500;
  }
  .body {
    padding: 4px 24px 12px;
    overflow-y: auto;
    overscroll-behavior: contain;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    flex-wrap: wrap;
    gap: 8px;
    padding: 8px 16px 16px;
  }
</style>
