<script lang="ts">
  import Modal from './Modal.svelte'

  let {
    title,
    text,
    confirm = 'Löschen',
    danger = true,
    onclose,
    onconfirm,
  }: { title: string; text: string; confirm?: string; danger?: boolean; onclose: () => void; onconfirm: () => void } = $props()
</script>

<Modal {title} {onclose}>
  <p>{text}</p>
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
    <button
      class={['btn', { filled: !danger, danger }]}


      onclick={() => {
        onclose()
        onconfirm()
      }}>{confirm}</button
    >
  {/snippet}
</Modal>
