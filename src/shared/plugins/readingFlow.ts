/**
 * A maximized card's reading flow (docs/renderer.md, "Maximized cards"): the
 * body, or a section or article directly in it that carries no class or style
 * of its own, so none draws a box. The card stylesheet lays out what stands in
 * it, and the frame script measures the drawings in it, so both read these.
 */
export const READING_FLOW = ":is(body, body > :is(section, article):not([class], [style]))";

/** A full-width drawing standing in the reading flow, alone or as a figure's. */
export const READING_FLOW_DRAWING = `:is(${READING_FLOW}, ${READING_FLOW} > figure:not(.inf-pictures)) > svg[width="100%"]`;

/**
 * The widest such drawing's width in px, which the frame script keeps on the
 * document's root (absent while there is none): a maximized reading column
 * is as wide as it, so the drawing, its caption and the text share one edge.
 */
export const READING_DRAWING_WIDTH = "--inf-drawing-width";
