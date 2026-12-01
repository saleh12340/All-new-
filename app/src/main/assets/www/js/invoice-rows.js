window.InvoiceEditor = (function () {
  function createEmptyRow() {
    return {
      productId: null,
      unitId: null,
      conversionFactor: '1',
      description: '',
      qty: '',
      lineTotal: '',
      unitPrice: '',
      calcMode: 'FROM_TOTAL' // User enters Total + Qty + Description -> Unit Price is derived
    };
  }

  function numVal(v) {
    const n = Number(toEnglishDigits(v));
    return Number.isFinite(n) ? n : 0;
  }

  function deriveRowFields(row) {
    const q = numVal(row.qty);
    if (row.calcMode === 'FROM_PRICE') {
      const p = numVal(row.unitPrice);
      row.lineTotal = (q > 0 && p >= 0 && row.unitPrice !== '') ? String(Number((q * p).toFixed(4))) : '';
    } else {
      const t = numVal(row.lineTotal);
      row.unitPrice = (q > 0 && row.lineTotal !== '') ? String(Number((t / q).toFixed(4))) : '';
    }
  }

  function isRowValid(row, invoiceType) {
    const qty = numVal(row.qty);
    const total = numVal(row.lineTotal);
    if (qty <= 0) return false;
    if (row.lineTotal === '' || total < 0) return false;
    if (invoiceType === 'ITEM_BASED') {
      return Boolean(row.productId) && row.description.trim().length > 0;
    }
    return row.description.trim().length > 0;
  }

  class RowManager {
    constructor(opts) {
      this.invoiceType = opts.invoiceType;
      this.transactionType = opts.transactionType;
      this.products = opts.products || [];
      this.units = opts.units || [];
      this.tbody = opts.tbody;
      this.onTotalsChanged = opts.onTotalsChanged;
      this.rows = opts.initialRows && opts.initialRows.length
        ? [...opts.initialRows.map(r => ({ ...r, calcMode: 'FROM_TOTAL' })), createEmptyRow()]
        : [createEmptyRow()];
      this.render();
    }

    setProducts(products) {
      this.products = products;
      this.render();
    }

    reset() {
      this.rows = [createEmptyRow()];
      this.render();
    }

    ensureTrailingEmptyRow() {
      const last = this.rows[this.rows.length - 1];
      if (isRowValid(last, this.invoiceType)) {
        this.rows.push(createEmptyRow());
        return true;
      }
      return false;
    }

    getValidRows() {
      return this.rows.filter(r => isRowValid(r, this.invoiceType));
    }

    computeSubtotal() {
      return this.getValidRows().reduce((sum, r) => sum + numVal(r.lineTotal), 0);
    }

    render() {
      // RTL Column Order: القيمة الإجمالية (input) | العدد (input) | التفاصيل (input/select) | سعر الوحدة (مستنتج)
      const html = this.rows.map((r, idx) => {
        const derivedDisplay = (numVal(r.qty) > 0 && r.lineTotal !== '')
          ? fmtNum(numVal(r.lineTotal) / numVal(r.qty))
          : '0';

        if (this.invoiceType === 'ITEM_BASED') {
          const prodOptions = ['<option value="">-- اختر صنف --</option>']
            .concat(this.products.map(pr =>
              `<option value="${pr.id}" ${Number(r.productId) === pr.id ? 'selected' : ''}>${escHtml(pr.name)} (${fmtNum(pr.stockQty)})</option>`
            )).join('');

          const prod = this.products.find(pr => pr.id === Number(r.productId));
          const unitOpts = this.buildUnitOptions(prod, r);

          return `
            <tr data-idx="${idx}">
              <td><input class="input js-total-inp" data-idx="${idx}" type="text" inputmode="decimal" placeholder="0" value="${escHtml(r.lineTotal)}" style="min-height:34px;text-align:center;padding:2px;font-weight:bold;" /></td>
              <td><input class="input js-qty" data-idx="${idx}" type="text" inputmode="decimal" placeholder="-" value="${escHtml(r.qty)}" style="min-height:34px;text-align:center;padding:2px;" /></td>
              <td>
                <div style="display:flex;gap:3px;align-items:center;">
                  <select class="input js-prod" data-idx="${idx}" style="min-height:34px;padding:2px 4px;font-size:11.5px;flex:1;">${prodOptions}</select>
                  ${this.rows.length > 1 ? `<button type="button" class="btn btn-sm btn-outline js-del" data-idx="${idx}" style="min-width:26px;padding:0 4px;">✕</button>` : ''}
                </div>
                ${prod ? `<select class="input js-unit" data-idx="${idx}" style="min-height:28px;padding:2px;font-size:10.5px;margin-top:2px;">${unitOpts}</select>` : ''}
                ${this.transactionType === 'PURCHASE' && prod ? `
                  <input class="input js-factor" data-idx="${idx}" type="text" inputmode="decimal" placeholder="معامل التحويل" value="${escHtml(r.conversionFactor)}" style="min-height:26px;font-size:10.5px;margin-top:2px;" />
                ` : ''}
              </td>
              <td style="text-align:center;font-weight:bold;color:var(--primary);background:#f8fafc;" class="js-derived-price">${derivedDisplay}</td>
            </tr>`;
        } else {
          return `
            <tr data-idx="${idx}">
              <td><input class="input js-total-inp" data-idx="${idx}" type="text" inputmode="decimal" placeholder="0" value="${escHtml(r.lineTotal)}" style="min-height:34px;text-align:center;padding:2px;font-weight:bold;" /></td>
              <td><input class="input js-qty" data-idx="${idx}" type="text" inputmode="decimal" placeholder="-" value="${escHtml(r.qty)}" style="min-height:34px;text-align:center;padding:2px;" /></td>
              <td>
                <div style="display:flex;gap:3px;align-items:center;">
                  <input class="input js-desc" data-idx="${idx}" type="text" placeholder="اكتب التفاصيل..." value="${escHtml(r.description)}" style="min-height:34px;padding:2px 6px;font-size:12px;flex:1;" />
                  ${this.rows.length > 1 ? `<button type="button" class="btn btn-sm btn-outline js-del" data-idx="${idx}" style="min-width:26px;padding:0 4px;">✕</button>` : ''}
                </div>
              </td>
              <td style="text-align:center;font-weight:bold;color:var(--primary);background:#f8fafc;" class="js-derived-price">${derivedDisplay}</td>
            </tr>`;
        }
      }).join('');

      this.tbody.innerHTML = html;
      this.bindEvents();
      this.onTotalsChanged(this.computeSubtotal(), this.getValidRows());
    }

    buildUnitOptions(prod, row) {
      if (!prod) return '';
      const opts = [{ unitId: prod.baseUnitId, name: prod.baseUnitName, factor: 1, sellPrice: prod.defaultSellPrice }];
      (prod.units || []).forEach(u => {
        if (u.unitId !== prod.baseUnitId) {
          opts.push({ unitId: u.unitId, name: u.unitName, factor: u.conversionFactor, sellPrice: u.sellPrice });
        }
      });
      if (this.transactionType === 'PURCHASE') {
        this.units.forEach(u => {
          if (!opts.some(o => o.unitId === u.id)) {
            opts.push({ unitId: u.id, name: u.name, factor: 1, sellPrice: 0 });
          }
        });
      }
      return opts.map(o =>
        `<option value="${o.unitId}" data-factor="${o.factor}" data-sell="${o.sellPrice}" ${Number(row.unitId || prod.baseUnitId) === o.unitId ? 'selected' : ''}>${escHtml(o.name)} (×${o.factor})</option>`
      ).join('');
    }

    bindEvents() {
      this.tbody.querySelectorAll('.js-prod').forEach(sel => {
        sel.onchange = () => {
          const idx = Number(sel.dataset.idx);
          const pid = Number(sel.value) || null;
          const prod = this.products.find(p => p.id === pid);
          const row = this.rows[idx];
          row.productId = pid;
          if (prod) {
            row.description = prod.name;
            row.unitId = prod.baseUnitId;
            row.conversionFactor = '1';
            if (!row.qty) row.qty = '1';
            if (row.lineTotal === '') {
              const basePrice = this.transactionType === 'SALE'
                ? (prod.defaultSellPrice || 0)
                : (prod.avgCost || 0);
              row.unitPrice = String(basePrice);
              row.calcMode = 'FROM_PRICE';
              deriveRowFields(row);
              row.calcMode = 'FROM_TOTAL';
            } else {
              deriveRowFields(row);
            }
          } else {
            row.description = '';
          }
          this.ensureTrailingEmptyRow();
          this.render();
        };
      });

      this.tbody.querySelectorAll('.js-unit').forEach(sel => {
        sel.onchange = () => {
          const idx = Number(sel.dataset.idx);
          const opt = sel.options[sel.selectedIndex];
          const row = this.rows[idx];
          row.unitId = Number(sel.value);
          row.conversionFactor = opt.dataset.factor || '1';
          if (this.transactionType === 'SALE') {
            const sell = Number(opt.dataset.sell || 0);
            const prod = this.products.find(p => p.id === Number(row.productId));
            const p = sell > 0 ? sell : (prod?.defaultSellPrice || 0) * Number(row.conversionFactor);
            row.unitPrice = String(p);
            row.calcMode = 'FROM_PRICE';
            deriveRowFields(row);
            row.calcMode = 'FROM_TOTAL';
          }
          this.ensureTrailingEmptyRow();
          this.render();
        };
      });

      const handleInput = (selector, field) => {
        this.tbody.querySelectorAll(selector).forEach(inp => {
          inp.oninput = () => {
            const idx = Number(inp.dataset.idx);
            const clean = field === 'description' ? inp.value : toEnglishDigits(inp.value);
            if (field !== 'description' && inp.value !== clean) inp.value = clean;
            const r = this.rows[idx];
            r[field] = clean;
            if (field === 'lineTotal' || field === 'qty') {
              r.calcMode = 'FROM_TOTAL';
              deriveRowFields(r);
            }

            const tr = inp.closest('tr');
            const q = numVal(r.qty);
            const t = numVal(r.lineTotal);
            tr.querySelector('.js-derived-price').textContent = (q > 0 && r.lineTotal !== '')
              ? fmtNum(t / q)
              : '0';

            if (this.ensureTrailingEmptyRow()) {
              this.render();
              const nextInp = this.tbody.querySelector(`tr[data-idx="${idx}"] ${selector}`);
              if (nextInp) nextInp.focus();
            } else {
              this.onTotalsChanged(this.computeSubtotal(), this.getValidRows());
            }
          };
        });
      };

      handleInput('.js-total-inp', 'lineTotal');
      handleInput('.js-qty', 'qty');
      handleInput('.js-desc', 'description');
      handleInput('.js-factor', 'conversionFactor');

      this.tbody.querySelectorAll('.js-del').forEach(btn => {
        btn.onclick = () => {
          const idx = Number(btn.dataset.idx);
          this.rows.splice(idx, 1);
          if (this.rows.length === 0) this.rows.push(createEmptyRow());
          this.render();
        };
      });
    }
  }

  return { RowManager };
})();
