/** Instagram draws the chosen photo itself, so pictures are let through until this is called with false or the page is loaded anew. */
export let pictures = (_on = true) => {};
export const whenComposing = (letThrough: (on?: boolean) => void) => { pictures = letThrough; };
