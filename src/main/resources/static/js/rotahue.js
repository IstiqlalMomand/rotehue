/*
 * RotaHue — the entire hand-written client-side footprint (HLD §4.3, §4.4, §4.5).
 *
 * Everything else is server-rendered HTML swapped by HTMX. This file does exactly three
 * things:
 *   1. attaches Spring Security's CSRF token to every HTMX request (§4.3);
 *   2. provides roving-tabindex keyboard navigation for the weekly grid (§4.4);
 *   3. registers the Alpine drag-to-select date-range picker used by the availability
 *      and holiday editors (§4.5).
 */

document.addEventListener('DOMContentLoaded', function () {
  // 1) CSRF — Spring Security protects all state-changing requests; HTMX isn't a <form>,
  //    so copy the token from the meta tags the shell renders onto each request header.
  document.body.addEventListener('htmx:configRequest', function (evt) {
    var token = document.querySelector('meta[name="_csrf"]');
    var header = document.querySelector('meta[name="_csrf_header"]');
    if (token && header && header.content) {
      evt.detail.headers[header.content] = token.content;
    }
  });

  // 4) Confirmation guard for destructive forms (e.g. Regenerate/Clear a draft): a plain
  //    confirm() gate declared via a data-confirm attribute — CSP-safe, no inline handlers.
  document.body.addEventListener('submit', function (evt) {
    var form = evt.target.closest ? evt.target.closest('form[data-confirm]') : null;
    if (form && !window.confirm(form.getAttribute('data-confirm'))) {
      evt.preventDefault();
    }
  });

  initGridKeyboardNav(document);
});

// HTMX swaps in fresh grid fragments after an action; re-wire keyboard nav for them.
document.addEventListener('htmx:afterSwap', function () {
  initGridKeyboardNav(document);
});

/**
 * Roving-tabindex keyboard navigation for the weekly grid (Accessibility NFR, §4.4).
 * A server-rendered <table> doesn't get arrow-key cell movement for free, so this adds
 * it: arrow keys move focus across the day-cell matrix; Enter/Space activates a cell's
 * action (e.g. fill an open shift). Only one cell is tabbable at a time (roving).
 */
function initGridKeyboardNav(root) {
  root.querySelectorAll('table.roster').forEach(function (grid) {
    if (grid.dataset.kbInit) {
      return; // already wired (guards against re-binding after swaps)
    }
    grid.dataset.kbInit = '1';

    var cells = Array.prototype.slice.call(grid.querySelectorAll('td[role="gridcell"]'));
    if (cells.length === 0) {
      return;
    }
    // Columns = day cells in the first body row, so Up/Down jump a whole week.
    var cols = cells[0].parentElement.querySelectorAll('td[role="gridcell"]').length || 1;
    cells.forEach(function (cell, i) { cell.tabIndex = i === 0 ? 0 : -1; });

    grid.addEventListener('keydown', function (e) {
      var idx = cells.indexOf(document.activeElement);
      if (idx < 0) {
        return;
      }
      if (e.key === 'Enter' || e.key === ' ') {
        var action = cells[idx].querySelector('button, a, [hx-get], [hx-post], [hx-patch]');
        if (action) {
          e.preventDefault();
          action.click();
        }
        return;
      }
      var next = idx;
      if (e.key === 'ArrowRight') next = Math.min(idx + 1, cells.length - 1);
      else if (e.key === 'ArrowLeft') next = Math.max(idx - 1, 0);
      else if (e.key === 'ArrowDown') next = Math.min(idx + cols, cells.length - 1);
      else if (e.key === 'ArrowUp') next = Math.max(idx - cols, 0);
      else return;

      e.preventDefault();
      cells[idx].tabIndex = -1;
      cells[next].tabIndex = 0;
      cells[next].focus();
    });
  });
}

/**
 * Alpine drag-to-select date-range picker (§4.5) — the one genuinely client-side widget.
 * Alpine owns the EPHEMERAL selection (which days are highlighted as you drag); on
 * confirm, the editor HTMX-posts the chosen set and the server re-renders authoritatively.
 * Usage: x-data="rangePicker(['2026-07-04','2026-07-05'])"; day buttons call select(d).
 */
document.addEventListener('alpine:init', function () {
  Alpine.data('rangePicker', function (preselected) {
    return {
      selected: preselected || [],
      dragging: false,
      isSelected: function (day) { return this.selected.indexOf(day) !== -1; },
      toggle: function (day) {
        var i = this.selected.indexOf(day);
        if (i === -1) { this.selected.push(day); } else { this.selected.splice(i, 1); }
      },
      startDrag: function (day) { this.dragging = true; this.toggle(day); },
      overDrag: function (day) {
        if (this.dragging && this.selected.indexOf(day) === -1) { this.selected.push(day); }
      },
      endDrag: function () { this.dragging = false; },
      // Serialised for the hx-vals payload the server saves (§4.5).
      asJson: function () { return JSON.stringify(this.selected); }
    };
  });
});
