/**
 * Demo data and demo mode (ADR-009, spec F5 §6, backlog H3). Uses other modules only through their
 * public API; no module depends on this one. Every bean here exists only in the {@code local} and
 * {@code demo} profiles and refuses {@code prod}.
 */
package dev.hossam.reporthub.demo;
