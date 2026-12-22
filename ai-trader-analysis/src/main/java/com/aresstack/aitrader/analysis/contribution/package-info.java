/**
 * Index contributions over time: which members carried, slowed or hardly touched a move of an
 * index. Pure calculation on aligned closing prices, without JavaFX, network or a clock.
 *
 * <p>Model for one member {@code j} and one interval {@code i} between two synchronised closes:
 * {@code contribution[j,i] = index level at the start × effective start weight × return}. Between
 * two index adjustments this equals {@code k[j] × price change} with a constant {@code k[j]},
 * which is how the weights are carried along with the prices here. A calculated contribution
 * says which price moved the index, never why.
 */
package com.aresstack.aitrader.analysis.contribution;
