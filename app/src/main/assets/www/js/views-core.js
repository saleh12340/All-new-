window.ViewsCore = (function () {
  function invBadgeHtml(invType, txType) {
    const cat = invType === 'ITEM_BASED'
      ? '<span class="badge badge-item">أصناف</span>'
      : '<span class="badge badge-free">حرة</span>';
    const dir = txType === 'SALE' ? 'مبيعات' : 'مشتريات';
    return `${cat} <span>${dir}</span>`;
  }

  async function renderDashboard(root) {
    const data = await NativeAPI.call('getDashboard');
    const s = data.summary;
    document.getElementById('hdrBizName').textContent = s.businessName || 'بقالة العزي';
    document.getElementById('hdrBizPhone').textContent = s.businessPhone || '776425052';

    const recInvHtml = (data.recentInvoices || []).map(inv => `
      <tr class="compact-row js-open-inv" data-id="${inv.id}">
        <td>#${inv.invoiceNumber}</td>
        <td>${invBadgeHtml(inv.invoiceType, inv.transactionType)}</td>
        <td>${escHtml(inv.partyName || 'نقدي')}</td>
        <td style="font-weight:bold;">${fmtNum(inv.total)}</td>
      </tr>`).join('') || '<tr><td colspan="4" style="text-align:center;color:var(--muted)">لا توجد فواتير بعد</td></tr>';

    const recTxHtml = (data.recentTx || []).map(tx => `
      <tr class="compact-row">
        <td>${escHtml(tx.partyName)}</td>
        <td>${escHtml(tx.description)}</td>
        <td style="color:var(--danger);">${tx.debit > 0 ? fmtNum(tx.debit) : '-'}</td>
        <td style="color:var(--success);">${tx.credit > 0 ? fmtNum(tx.credit) : '-'}</td>
      </tr>`).join('') || '<tr><td colspan="4" style="text-align:center;color:var(--muted)">لا توجد حركات حسابية</td></tr>';

    root.innerHTML = `
      <div class="kpi-grid">
        <div class="kpi-box"><div class="kpi-label">مستحقات العملاء (لنا)</div><div class="kpi-val pos">${fmtNum(s.totalCustomerReceivables)}</div></div>
        <div class="kpi-box"><div class="kpi-label">التزامات الموردين (علينا)</div><div class="kpi-val neg">${fmtNum(s.totalSupplierPayables)}</div></div>
        <div class="kpi-box"><div class="kpi-label">مبيعات اليوم</div><div class="kpi-val">${fmtNum(s.dailySales)}</div></div>
        <div class="kpi-box"><div class="kpi-label">مشتريات اليوم</div><div class="kpi-val">${fmtNum(s.dailyPurchases)}</div></div>
        <div class="kpi-box full"><span class="kpi-label">إجمالي قيمة المخزون الحالي</span><span class="kpi-val">${fmtNum(s.inventoryValue)}</span></div>
      </div>

      <div class="panel">
        <div class="panel-title"><span>إجراءات سريعة</span><span style="font-size:11px;color:var(--muted);">أصناف (أخضر) / حرة (ذهبي)</span></div>
        <div class="quick-grid">
          <button class="q-btn item-type" data-qa="inv_item_sale"><span>فاتورة مبيعات أصناف</span><span>📦</span></button>
          <button class="q-btn item-type" data-qa="inv_item_purchase"><span>فاتورة مشتريات أصناف</span><span>📥</span></button>
          <button class="q-btn free-type" data-qa="inv_free_sale"><span>فاتورة مبيعات حرة</span><span>✍️</span></button>
          <button class="q-btn free-type" data-qa="inv_free_purchase"><span>فاتورة مشتريات حرة</span><span>📝</span></button>
          <button class="q-btn" data-qa="add_customer"><span>إضافة عميل</span><span>👤+</span></button>
          <button class="q-btn" data-qa="add_supplier"><span>إضافة مورد</span><span>🚚+</span></button>
          <button class="q-btn" data-qa="cust_tx"><span>حركة / سند عميل</span><span>💵</span></button>
          <button class="q-btn" data-qa="supp_tx"><span>حركة / سند مورد</span><span>💳</span></button>
          <button class="q-btn" data-qa="receipt_voucher"><span>سند قبض</span><span>⬇️</span></button>
          <button class="q-btn" data-qa="payment_voucher"><span>سند صرف</span><span>⬆️</span></button>
          <button class="q-btn" data-qa="add_expense" style="grid-column:1 / -1;"><span>تسجيل مصروف</span><span>💸</span></button>
        </div>
      </div>

      <div class="panel">
        <div class="panel-title"><span>أحدث الفواتير</span></div>
        <table class="data-table">
          <thead><tr><th>رقم</th><th>النوع</th><th>الطرف</th><th>الإجمالي</th></tr></thead>
          <tbody>${recInvHtml}</tbody>
        </table>
      </div>

      <div class="panel">
        <div class="panel-title"><span>أحدث الحركات الحسابية</span></div>
        <table class="data-table">
          <thead><tr><th>الحساب</th><th>البيان</th><th>مدين</th><th>دائن</th></tr></thead>
          <tbody>${recTxHtml}</tbody>
        </table>
      </div>`;

    root.querySelectorAll('.js-open-inv').forEach(tr => {
      tr.onclick = () => openInvoicePaperModal(Number(tr.dataset.id));
    });
    root.querySelectorAll('[data-qa]').forEach(btn => {
      btn.onclick = () => AppRouter.handleQuickAction(btn.dataset.qa);
    });
  }

  let currentInvTab = { invType: 'FREE', txType: 'SALE' };

  async function renderInvoicesHub(root, preset) {
    if (preset) currentInvTab = { invType: 'FREE', txType: preset.txType || 'SALE' };
    currentInvTab.invType = 'FREE';
    const now = Date.now();
    const res = await NativeAPI.call('listInvoices', {
      invoiceType: currentInvTab.invType,
      transactionType: currentInvTab.txType,
      fromMs: 0,
      toMs: now + 86400000
    });

    const isItem = currentInvTab.invType === 'ITEM_BASED';
    const isSale = currentInvTab.txType === 'SALE';
    const rowsHtml = (res.items || []).map(inv => `
      <tr class="compact-row">
        <td><strong>#${inv.invoiceNumber}</strong></td>
        <td>${invBadgeHtml(inv.invoiceType, inv.transactionType)}</td>
        <td>${escHtml(inv.partyName)}<br><small style="color:var(--muted)">${new Date(inv.invoiceDate).toLocaleDateString('en-CA')}</small></td>
        <td><strong>${fmtNum(inv.total)}</strong><br><small>متبقي: ${fmtNum(inv.remaining)}</small></td>
        <td>
          <button class="btn btn-sm btn-outline js-preview" data-id="${inv.id}">عرض</button>
          <button class="btn btn-sm btn-outline js-edit" data-id="${inv.id}">تعديل</button>
        </td>
      </tr>`).join('') || '<tr><td colspan="5" style="text-align:center;color:var(--muted);">لا توجد فواتير في هذا التصنيف</td></tr>';

    root.innerHTML = `
      <div class="tabs">
        <button class="tab-btn ${isSale ? 'active free-tab' : ''}" data-it="FREE" data-tx="SALE">مبيعات حرة</button>
        <button class="tab-btn ${!isSale ? 'active free-tab' : ''}" data-it="FREE" data-tx="PURCHASE">مشتريات حرة</button>
      </div>

      <div class="panel" style="display:flex;justify-content:space-between;align-items:center;">
        <div>
          <strong>${isSale ? 'سجل فواتير المبيعات الحرة' : 'سجل فواتير المشتريات الحرة'}</strong>
        </div>
        <button class="btn ${isItem ? 'btn-item' : 'btn-free'}" id="btnNewInvoice">+ فاتورة جديدة</button>
      </div>

      <div class="panel">
        <table class="data-table">
          <thead><tr><th>رقم</th><th>التصنيف</th><th>الطرف / التاريخ</th><th>المبلغ</th><th>إجراء</th></tr></thead>
          <tbody>${rowsHtml}</tbody>
        </table>
      </div>`;

    root.querySelectorAll('.tab-btn').forEach(b => {
      b.onclick = () => renderInvoicesHub(root, { invType: b.dataset.it, txType: b.dataset.tx });
    });
    document.getElementById('btnNewInvoice').onclick = () =>
      openInvoiceEditor(root, currentInvTab.invType, currentInvTab.txType, null);

    root.querySelectorAll('.js-preview').forEach(b => {
      b.onclick = () => openInvoicePaperModal(Number(b.dataset.id));
    });
    root.querySelectorAll('.js-edit').forEach(b => {
      b.onclick = async () => {
        const d = await NativeAPI.call('getInvoiceDetail', { invoiceId: Number(b.dataset.id) });
        openInvoiceEditor(root, d.invoice.invoiceType, d.invoice.transactionType, d);
      };
    });
  }

  async function openInvoiceEditor(root, invoiceType, transactionType, editData) {
    invoiceType = 'FREE';
    const isItem = false;
    const isSale = transactionType === 'SALE';
    const [partyRes, catRes, dashRes] = await Promise.all([
      NativeAPI.call('listParties', { partyType: isSale ? 'CUSTOMER' : 'SUPPLIER', query: '' }),
      Promise.resolve({ products: [], units: [], categories: [] }),
      NativeAPI.call('getDashboard')
    ]);

    const bizName = dashRes.summary.businessName || 'بقالة العزي';
    const bizPhone = dashRes.summary.businessPhone || '776425052';
    const inv = editData?.invoice;
    const draftKey = 'alazzi.free-invoice.draft.v2.' + transactionType + '.' + (inv?.id || 'new');
    let restoredDraft = null;
    if (!editData) {
      try { restoredDraft = JSON.parse(localStorage.getItem(draftKey) || 'null'); } catch (_) { restoredDraft = null; }
    }
    let reqId = restoredDraft?.requestId || ('inv_' + Date.now() + '_' + Math.random().toString(36).slice(2, 8));
    const todayStr = new Date(inv?.invoiceDate || restoredDraft?.invoiceDate || Date.now()).toLocaleDateString('en-CA');
    const partyOptions = [`<option value="">-- ${isSale ? 'عميل نقدي' : 'مورد نقدي'} --</option>`]
      .concat((partyRes.items || []).map(p =>
        `<option value="${p.id}" ${(isSale ? (inv?.customerId ?? restoredDraft?.partyId) : (inv?.supplierId ?? restoredDraft?.partyId)) === p.id ? 'selected' : ''}>${escHtml(p.name)} (${fmtNum(p.balance)})</option>`
      )).join('');

    const catTag = '<span class="badge badge-free">فاتورة حرة</span>';

    root.innerHTML = `
      <div class="panel" style="padding:6px 8px;display:flex;justify-content:space-between;align-items:center;border-right:4px solid ${isItem ? 'var(--item-accent)' : 'var(--free-accent)'};">
        <div>${catTag} <strong>${isSale ? 'مبيعات' : 'مشتريات'}</strong> <span class="badge badge-cash">حفظ تلقائي مفعل</span></div>
        <div style="display:flex;gap:4px;">
          <button class="btn btn-sm btn-outline" id="btnBackInv">رجوع</button>
        </div>
      </div>

      <div class="paper-root a4" style="padding:10px;">
        <div class="inv-top">
          <div class="inv-brand-ar">${escHtml(bizName)} &nbsp; ت: ${escHtml(bizPhone)}</div>
          <div class="inv-badge">AZ</div>
          <div class="inv-brand-en">للتجارة العامة &nbsp; ${escHtml(bizPhone)}</div>
        </div>

        <div class="inv-row-party">
          <div class="inv-party-field">
            <span>${isSale ? 'المطلوب من الأخ/' : 'المورد/'}</span>
            <select class="input" id="invParty" style="min-height:34px;padding:2px 6px;border:none;border-bottom:1.5px dotted var(--ink);border-radius:0;flex:1;">${partyOptions}</select>
          </div>
          <div class="inv-title-pill">${isSale ? 'فاتورة بيع' : 'فاتورة شراء'}</div>
          <div class="inv-pay-checks">
            <select class="input" id="invPayType" style="min-height:32px;padding:2px 6px;font-size:12px;">
              <option value="CASH" ${(inv?.paymentType || restoredDraft?.paymentType || 'CASH') === 'CASH' ? 'selected' : ''}>نقداً</option>
              <option value="CREDIT" ${(inv?.paymentType || restoredDraft?.paymentType) === 'CREDIT' ? 'selected' : ''}>آجل</option>
              <option value="PARTIAL" ${(inv?.paymentType || restoredDraft?.paymentType) === 'PARTIAL' ? 'selected' : ''}>جزئي</option>
            </select>
          </div>
        </div>

        <div class="inv-meta">
          <div class="inv-date-inline"><span>التاريخ:</span><span class="inv-dotted-val">${todayStr}</span></div>
          <div style="display:flex;align-items:center;gap:4px;">
            <span style="font-weight:bold;">الرقم:</span>
            <span class="inv-num-pill">${inv ? String(inv.invoiceNumber).padStart(4, '0') : 'جديد'}</span>
          </div>
        </div>

        <div class="inv-frame">
          <table class="inv-table">
            <thead>
              <tr>
                <th class="col-total">القيمة الإجمالية</th>
                <th class="col-qty">العدد</th>
                <th class="col-desc">التفاصيـــــل</th>
                <th class="col-price">سعر الوحدة</th>
              </tr>
            </thead>
            <tbody id="invRowsBody"></tbody>
          </table>

          <div class="inv-totals-split">
            <div class="inv-total-box"><span>الإجمالي الكلي:</span><span class="red-val" id="lblTotal">0</span></div>
            <div class="inv-total-box"><span>عدد الأصناف:</span><span id="lblCount">0</span></div>
            <div class="inv-total-box"><span>الخصم:</span><input class="input" id="invDiscount" type="text" inputmode="decimal" value="${inv ? inv.discount : (restoredDraft?.discount ?? 0)}" style="min-height:28px;width:72px;text-align:center;padding:2px;" /></div>
            <div class="inv-total-box"><span>المدفوع:</span><input class="input" id="invPaid" type="text" inputmode="decimal" value="${inv ? inv.paid : (restoredDraft?.paid ?? 0)}" style="min-height:28px;width:72px;text-align:center;padding:2px;" /></div>
            <div class="inv-total-box" style="grid-column:1 / -1;border-bottom:none;">
              <span>المتبقي: <strong id="lblRem">0</strong></span>
              <input class="input" id="invNotes" type="text" placeholder="ملاحظات..." value="${escHtml(inv?.notes || restoredDraft?.notes || '')}" style="min-height:28px;width:62%;padding:2px 6px;font-size:12px;" />
            </div>
          </div>
        </div>

        <div class="inv-terms">البضاعة المباعة لا ترد ولا تستبدل بعد خروجها من المحل.</div>
        <div class="inv-signatures">
          <div>توقيع البائع: ......................</div>
          <div>توقيع المشتري: ......................</div>
        </div>
      </div>

      <div class="inv-editor-bar">
        <button type="button" class="inv-act-btn inv-act-print" id="btnPrintOrPreview">🖨️ طباعة</button>
        <button type="button" class="inv-act-btn inv-act-hist" id="btnHistInv">📜 السجل</button>
        <button type="button" class="inv-act-btn inv-act-save" id="btnSaveInvoice">💾 حفظ</button>
        <button type="button" class="inv-act-btn inv-act-new" id="btnNewReset">📄 جديد</button>
      </div>`;

    document.getElementById('btnBackInv').onclick = () => {
      scheduleDraftSave();
      flushDraftSave();
      window.__invoiceEditorBack = null;
      renderInvoicesHub(root, { invType: 'FREE', txType: transactionType });
    };
    document.getElementById('btnHistInv').onclick = () => renderInvoicesHub(root, { invType: invoiceType, txType: transactionType });

    const initialRows = editData
      ? (editData.items || []).map(it => ({
          productId: null, unitId: null, conversionFactor: '1',
          description: it.description, qty: String(it.qty),
          lineTotal: String(it.lineTotal), unitPrice: String(it.unitPrice)
        }))
      : (restoredDraft?.items || []);

    const discEl = document.getElementById('invDiscount');
    const paidEl = document.getElementById('invPaid');
    const payTypeEl = document.getElementById('invPayType');

    let rowMgr = null;
    let draftTimer = null;
    let pendingDraftJson = null;
    function flushDraftSave() {
      clearTimeout(draftTimer);
      if (!pendingDraftJson) return;
      try { localStorage.setItem(draftKey, pendingDraftJson); }
      catch (_) { showToast('تعذر حفظ المسودة تلقائياً؛ مساحة التخزين ممتلئة'); }
      pendingDraftJson = null;
    }
    function scheduleDraftSave() {
      if (!rowMgr || !document.getElementById('invParty')) return;
      const draft = {
        version: 2, requestId: reqId, transactionType, invoiceType: 'FREE',
        invoiceDate: Date.now(), partyId: Number(document.getElementById('invParty').value) || null,
        paymentType: payTypeEl.value, discount: toEnglishDigits(discEl.value || '0'),
        paid: toEnglishDigits(paidEl.value || '0'), notes: document.getElementById('invNotes').value,
        items: rowMgr.rows.map(r => ({ description: r.description, qty: r.qty, lineTotal: r.lineTotal, unitPrice: r.unitPrice })),
        updatedAt: Date.now()
      };
      pendingDraftJson = JSON.stringify(draft);
      clearTimeout(draftTimer);
      draftTimer = setTimeout(flushDraftSave, 350);
    }
    if (window.__invoiceDraftFlushHandler) {
      window.removeEventListener('pagehide', window.__invoiceDraftFlushHandler);
      document.removeEventListener('visibilitychange', window.__invoiceDraftFlushHandler);
    }
    window.__invoiceDraftFlushHandler = () => {
      if (document.visibilityState === 'hidden' || !document.visibilityState) flushDraftSave();
    };
    window.addEventListener('pagehide', window.__invoiceDraftFlushHandler);
    document.addEventListener('visibilitychange', window.__invoiceDraftFlushHandler);

    function refreshTotals(sub, validCount) {
      const disc = Number(toEnglishDigits(discEl.value)) || 0;
      const net = Math.max(0, sub - disc);
      if (payTypeEl.value === 'CASH') paidEl.value = String(net);
      else if (payTypeEl.value === 'CREDIT') paidEl.value = '0';
      const paid = Math.min(net, Math.max(0, Number(toEnglishDigits(paidEl.value)) || 0));
      document.getElementById('lblTotal').textContent = fmtNum(net);
      document.getElementById('lblCount').textContent = String(validCount ?? rowMgr.getValidRows().length);
      document.getElementById('lblRem').textContent = fmtNum(net - paid);
    }

    rowMgr = new InvoiceEditor.RowManager({
      invoiceType: 'FREE', transactionType, products: [], units: [],
      tbody: document.getElementById('invRowsBody'), initialRows,
      onTotalsChanged: (sub, validRows) => {
        refreshTotals(sub, validRows.length);
        scheduleDraftSave();
      }
    });
    scheduleDraftSave();
    window.__invoiceEditorBack = () => {
      scheduleDraftSave();
      flushDraftSave();
      renderInvoicesHub(root, { invType: 'FREE', txType: transactionType });
      window.__invoiceEditorBack = null;
      return true;
    };

    discEl.oninput = () => { discEl.value = toEnglishDigits(discEl.value); refreshTotals(rowMgr.computeSubtotal()); scheduleDraftSave(); };
    paidEl.oninput = () => { paidEl.value = toEnglishDigits(paidEl.value); refreshTotals(rowMgr.computeSubtotal()); scheduleDraftSave(); };
    payTypeEl.onchange = () => { refreshTotals(rowMgr.computeSubtotal()); scheduleDraftSave(); };
    document.getElementById('invParty').onchange = scheduleDraftSave;
    document.getElementById('invNotes').oninput = scheduleDraftSave;

    document.getElementById('btnNewReset').onclick = () => {
      reqId = 'inv_' + Date.now() + '_' + Math.random().toString(36).slice(2, 8);
      discEl.value = '0';
      paidEl.value = '0';
      document.getElementById('invNotes').value = '';
      document.getElementById('invParty').value = '';
      payTypeEl.value = 'CASH';
      rowMgr.reset();
      localStorage.removeItem(draftKey);
      scheduleDraftSave();
    };

    const quickProdBtn = document.getElementById('btnQuickProd');
    if (quickProdBtn) {
      quickProdBtn.onclick = () => openProductModal(null, catRes.units, catRes.categories, async () => {
        const updated = await NativeAPI.call('listProducts', { query: '' });
        rowMgr.setProducts(updated.products || []);
      });
    }

    let savingLock = false;
    async function saveCurrentInvoice(openPreviewAfter) {
      if (savingLock) return;
      const validRows = rowMgr.getValidRows();
      if (!validRows.length) { showToast('يرجى إدخال بند واحد صالح على الأقل'); return; }
      savingLock = true;
      const saveBtn = document.getElementById('btnSaveInvoice');
      saveBtn.disabled = true;
      try {
        const partyId = Number(document.getElementById('invParty').value) || null;
        InvoiceEditor.rememberSuggestions(validRows, transactionType);
        const res = await NativeAPI.call('saveInvoice', {
          editInvoiceId: inv?.id || null,
          clientRequestId: reqId,
          invoiceType,
          transactionType,
          paymentType: payTypeEl.value,
          customerId: isSale ? partyId : null,
          supplierId: isSale ? null : partyId,
          discount: toEnglishDigits(discEl.value || '0'),
          paid: toEnglishDigits(paidEl.value || '0'),
          notes: document.getElementById('invNotes').value,
          items: validRows
        });
        clearTimeout(draftTimer);
        pendingDraftJson = null;
        localStorage.removeItem(draftKey);
        window.__invoiceEditorBack = null;
        showToast('تم حفظ الفاتورة بنجاح');
        await renderInvoicesHub(root, { invType: 'FREE', txType: transactionType });
        if (openPreviewAfter && res.invoiceId) {
          openInvoicePaperModal(res.invoiceId);
        }
      } catch (e) {
        showToast(e.message);
      } finally {
        savingLock = false;
        saveBtn.disabled = false;
      }
    }

    document.getElementById('btnSaveInvoice').onclick = () => saveCurrentInvoice(false);
    document.getElementById('btnPrintOrPreview').onclick = () => {
      if (inv?.id && rowMgr.getValidRows().length > 0) saveCurrentInvoice(true);
      else saveCurrentInvoice(true);
    };
  }

  async function openInvoicePaperModal(invoiceId) {
    const d = await NativeAPI.call('getInvoiceDetail', { invoiceId });
    const inv = d.invoice;
    const isSale = inv.transactionType === 'SALE';
    const isCash = inv.paymentType === 'CASH';
    const isCredit = inv.paymentType === 'CREDIT';
    const isPartial = inv.paymentType === 'PARTIAL';
    const catAr = 'حرة';
    const dateStr = new Date(inv.invoiceDate).toLocaleDateString('en-CA');
    const paddedNum = String(inv.invoiceNumber).padStart(4, '0');

    const rowsHtml = (d.items || []).map(it => `
      <tr>
        <td>${fmtNum(it.lineTotal)}</td>
        <td>${fmtNum(it.qty)}</td>
        <td class="col-desc">${escHtml(it.description)}</td>
        <td>${fmtNum(it.unitPrice)}</td>
      </tr>`).join('');

    let format = 'w80';
    const renderModal = () => {
      const sheet = document.getElementById('modalSheet');
      sheet.innerHTML = `
        <div class="modal-head">
          <strong>معاينة الفاتورة الورقية</strong>
          <button class="btn btn-sm btn-outline" id="btnCloseModal">إغلاق</button>
        </div>
        <div class="tabs">
          <button class="tab-btn ${format === 'a4' ? 'active' : ''}" data-fmt="a4">A4</button>
          <button class="tab-btn ${format === 'w80' ? 'active' : ''}" data-fmt="w80">80mm حراري</button>
          <button class="tab-btn ${format === 'w58' ? 'active' : ''}" data-fmt="w58">58mm حراري</button>
        </div>
        <div style="overflow-x:auto;">
          <div class="paper-root ${format}">
            <div class="inv-top">
              <div class="inv-brand-ar">${escHtml(d.businessName)} &nbsp; ت: ${escHtml(d.businessPhone)}</div>
              <div class="inv-badge">AZ</div>
              <div class="inv-brand-en">للتجارة العامة &nbsp; ${escHtml(d.businessPhone)}</div>
            </div>
            <div class="inv-row-party">
              <div class="inv-party-field">
                <span>${isSale ? 'المطلوب من الأخ/' : 'المورد/'}</span>
                <span class="inv-dotted-val">${escHtml(d.partyName)}</span>
              </div>
              <div class="inv-title-pill">${isSale ? 'فاتورة بيع' : 'فاتورة شراء'} [${catAr}]</div>
              <div class="inv-pay-checks">
                <span class="inv-radio"><span class="inv-radio-dot ${isCash ? 'checked' : ''}"></span>نقداً</span>
                <span class="inv-radio"><span class="inv-radio-dot ${isCredit ? 'checked' : ''}"></span>آجل</span>
                ${isPartial ? '<span class="inv-radio"><span class="inv-radio-dot checked"></span>جزئي</span>' : ''}
              </div>
            </div>
            <div class="inv-meta">
              <div class="inv-date-inline"><span>التاريخ:</span><span class="inv-dotted-val">${dateStr}</span></div>
              <div style="display:flex;align-items:center;gap:4px;">
                <span style="font-weight:bold;">الرقم:</span>
                <span class="inv-num-pill">${paddedNum}</span>
              </div>
            </div>
            <div class="inv-frame">
              <table class="inv-table">
                <thead>
                  <tr>
                    <th class="col-total">القيمة الإجمالية</th>
                    <th class="col-qty">العدد</th>
                    <th class="col-desc">التفاصيـــــل</th>
                    <th class="col-price">سعر الوحدة</th>
                  </tr>
                </thead>
                <tbody>${rowsHtml}</tbody>
              </table>
              <div class="inv-totals-split">
                <div class="inv-total-box"><span>الإجمالي الكلي:</span><span class="red-val">${fmtNum(inv.total)}</span></div>
                <div class="inv-total-box"><span>عدد الأصناف:</span><span>${(d.items || []).length}</span></div>
                <div class="inv-total-box"><span>الخصم:</span><span>${fmtNum(inv.discount)}</span></div>
                <div class="inv-total-box"><span>المدفوع / المتبقي:</span><span>${fmtNum(inv.paid)} / ${fmtNum(inv.remaining)}</span></div>
              </div>
            </div>
            <div class="inv-terms">البضاعة المباعة لا ترد ولا تستبدل بعد خروجها من المحل.</div>
            <div class="inv-signatures">
              <div>توقيع البائع: ......................</div>
              <div>توقيع المشتري: ......................</div>
            </div>
          </div>
        </div>
        <div class="form-row" style="margin-top:10px;">
          <button class="btn btn-primary" style="flex:1" id="btnPrintInv">🖨️ طباعة</button>
          <button class="btn btn-outline" style="flex:1" id="btnPdfInv">📄 PDF</button>
          <button class="btn btn-outline" style="flex:1" id="btnPngInv">🖼️ صورة</button>
          <button class="btn btn-danger" id="btnDelInv">🗑️ حذف</button>
        </div>`;

      document.getElementById('btnCloseModal').onclick = closeModal;
      sheet.querySelectorAll('[data-fmt]').forEach(b => { b.onclick = () => { format = b.dataset.fmt; renderModal(); }; });
      const fmtCode = format === 'a4' ? 'A4' : (format === 'w58' ? '58' : '80');
      document.getElementById('btnPrintInv').onclick = () => runDocAction('PRINT', fmtCode);
      document.getElementById('btnPdfInv').onclick = () => runDocAction('PDF', fmtCode);
      document.getElementById('btnPngInv').onclick = () => runDocAction('PNG', fmtCode);
      document.getElementById('btnDelInv').onclick = async () => {
        if (!confirm('هل تريد حذف هذه الفاتورة وعكس قيودها ومخزونها؟')) return;
        try {
          await NativeAPI.call('deleteInvoice', { invoiceId });
          closeModal();
          showToast('تم حذف الفاتورة وعكس أثرها');
          AppRouter.refresh();
        } catch (e) { showToast(e.message); }
      };
    };

    async function runDocAction(mode, fmtCode) {
      try {
        await NativeAPI.call('exportOrPrintInvoice', { invoiceId, format: fmtCode, mode });
        if (mode === 'PRINT') showToast('تم إرسال الفاتورة إلى الطابعة');
      } catch (e) { showToast(e.message); }
    }

    openModal();
    renderModal();
  }

  async function renderInventory(root) {
    const res = await NativeAPI.call('listProducts', { query: '' });
    const rowsHtml = (res.products || []).map(p => `
      <tr class="compact-row">
        <td><strong>${escHtml(p.name)}</strong><br><small style="color:var(--muted)">${escHtml(p.baseUnitName)}</small></td>
        <td style="font-weight:bold;color:${p.stockQty <= p.minStockAlert ? 'var(--danger)' : 'var(--text)'}">${fmtNum(p.stockQty)}</td>
        <td>${fmtNum(p.avgCost)}</td>
        <td>${fmtNum(p.defaultSellPrice)}</td>
        <td>
          <button class="btn btn-sm btn-outline js-edit-p" data-id="${p.id}">تعديل</button>
          <button class="btn btn-sm btn-outline js-adj-p" data-id="${p.id}">جرد</button>
        </td>
      </tr>`).join('') || '<tr><td colspan="5" style="text-align:center;color:var(--muted);">لا توجد أصناف مسجلة</td></tr>';

    root.innerHTML = `
      <div class="panel" style="display:flex;justify-content:space-between;align-items:center;">
        <strong>إدارة المنتجات والمخزون</strong>
        <div style="display:flex;gap:4px;">
          <button class="btn btn-sm btn-outline" id="btnMovements">الحركة</button>
          <button class="btn btn-sm btn-item" id="btnAddProd">+ صنف جديد</button>
        </div>
      </div>
      <div class="panel">
        <table class="data-table">
          <thead><tr><th>الصنف</th><th>الرصيد</th><th>التكلفة</th><th>البيع</th><th>إجراء</th></tr></thead>
          <tbody>${rowsHtml}</tbody>
        </table>
      </div>`;

    document.getElementById('btnAddProd').onclick = () =>
      openProductModal(null, res.units, res.categories, () => renderInventory(root));
    document.getElementById('btnMovements').onclick = () => openStockMovementsModal();
    root.querySelectorAll('.js-edit-p').forEach(b => {
      b.onclick = () => {
        const prod = res.products.find(x => x.id === Number(b.dataset.id));
        openProductModal(prod, res.units, res.categories, () => renderInventory(root));
      };
    });
    root.querySelectorAll('.js-adj-p').forEach(b => {
      b.onclick = () => {
        const prod = res.products.find(x => x.id === Number(b.dataset.id));
        openAdjustStockModal(prod, () => renderInventory(root));
      };
    });
  }

  function openProductModal(prod, units, categories, onSaved) {
    const unitOpts = (units || []).map(u => `<option value="${u.id}" ${prod?.baseUnitId === u.id ? 'selected' : ''}>${escHtml(u.name)}</option>`).join('');
    const catOpts = ['<option value="">-- بدون تصنيف --</option>'].concat((categories || []).map(c => `<option value="${c.id}" ${prod?.categoryId === c.id ? 'selected' : ''}>${escHtml(c.name)}</option>`)).join('');
    const extraUnit = (prod?.units || []).find(u => u.unitId !== prod.baseUnitId);
    const extraUnitOpts = ['<option value="">-- وحدة كبرى إضافية (اختياري) --</option>'].concat((units || []).map(u => `<option value="${u.id}" ${extraUnit?.unitId === u.id ? 'selected' : ''}>${escHtml(u.name)}</option>`)).join('');

    const sheet = document.getElementById('modalSheet');
    sheet.innerHTML = `
      <div class="modal-head"><strong>${prod ? 'تعديل صنف' : 'إضافة صنف جديد'}</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <div class="field" style="margin-bottom:6px;"><label>اسم الصنف</label><input class="input" id="pName" value="${escHtml(prod?.name || '')}" /></div>
      <div class="form-row">
        <div class="field"><label>الوحدة الأساسية (الأصغر)</label><select class="input" id="pBaseUnit">${unitOpts}</select></div>
        <div class="field"><label>التصنيف</label><select class="input" id="pCat">${catOpts}</select></div>
      </div>
      <div class="form-row">
        <div class="field"><label>سعر البيع الافتراضي (للوحدة الأساسية)</label><input class="input" id="pSell" inputmode="decimal" value="${prod?.defaultSellPrice || 0}" /></div>
        <div class="field"><label>حد التنبيه للكمية</label><input class="input" id="pMin" inputmode="decimal" value="${prod?.minStockAlert || 0}" /></div>
      </div>
      <div class="panel" style="background:#f8fafc;">
        <div style="font-size:12px;font-weight:bold;margin-bottom:4px;">وحدة التحويل الكبرى (مثال: كرتون = 24 حبة)</div>
        <div class="form-row">
          <div class="field"><label>الوحدة الكبرى</label><select class="input" id="pExtraUnit">${extraUnitOpts}</select></div>
          <div class="field"><label>معامل التحويل</label><input class="input" id="pExtraFactor" inputmode="decimal" value="${extraUnit?.conversionFactor || ''}" placeholder="24" /></div>
          <div class="field"><label>سعر بيع الكبرى</label><input class="input" id="pExtraSell" inputmode="decimal" value="${extraUnit?.sellPrice || ''}" placeholder="0" /></div>
        </div>
      </div>
      <button class="btn btn-item" style="width:100%;" id="btnSaveProd">حفظ الصنف</button>`;
    openModal();
    document.getElementById('btnSaveProd').onclick = async () => {
      const extraUid = Number(document.getElementById('pExtraUnit').value) || null;
      const extraFac = toEnglishDigits(document.getElementById('pExtraFactor').value || '0');
      const extraUnits = (extraUid && Number(extraFac) > 0)
        ? [{ unitId: extraUid, conversionFactor: extraFac, sellPrice: toEnglishDigits(document.getElementById('pExtraSell').value || '0') }]
        : [];
      try {
        await NativeAPI.call('saveProduct', {
          id: prod?.id || null,
          name: document.getElementById('pName').value,
          categoryId: Number(document.getElementById('pCat').value) || null,
          baseUnitId: Number(document.getElementById('pBaseUnit').value),
          defaultSellPrice: toEnglishDigits(document.getElementById('pSell').value || '0'),
          minStockAlert: toEnglishDigits(document.getElementById('pMin').value || '0'),
          extraUnits
        });
        closeModal();
        showToast('تم حفظ الصنف');
        onSaved();
      } catch (e) { showToast(e.message); }
    };
  }

  function openAdjustStockModal(prod, onSaved) {
    const sheet = document.getElementById('modalSheet');
    sheet.innerHTML = `
      <div class="modal-head"><strong>تسوية مخزنية: ${escHtml(prod.name)}</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <div class="form-row">
        <div class="field"><label>الكمية الجديدة (${escHtml(prod.baseUnitName)})</label><input class="input" id="adjQty" inputmode="decimal" value="${prod.stockQty}" /></div>
        <div class="field"><label>متوسط التكلفة المعدّل</label><input class="input" id="adjCost" inputmode="decimal" value="${prod.avgCost}" /></div>
      </div>
      <div class="field" style="margin-bottom:8px;"><label>سبب التسوية</label><input class="input" id="adjNotes" placeholder="جرد يدوي" /></div>
      <button class="btn btn-primary" style="width:100%;" id="btnSaveAdj">تطبيق التسوية</button>`;
    openModal();
    document.getElementById('btnSaveAdj').onclick = async () => {
      try {
        await NativeAPI.call('adjustStock', {
          productId: prod.id,
          newQty: toEnglishDigits(document.getElementById('adjQty').value),
          newAvgCost: toEnglishDigits(document.getElementById('adjCost').value),
          notes: document.getElementById('adjNotes').value
        });
        closeModal();
        showToast('تم تحديث المخزون');
        onSaved();
      } catch (e) { showToast(e.message); }
    };
  }

  async function openStockMovementsModal() {
    const res = await NativeAPI.call('listStockMovements', { productId: null, fromMs: 0, toMs: Date.now() + 86400000 });
    const rows = (res.items || []).map(m => `
      <tr>
        <td>${escHtml(m.productName)}</td>
        <td>${escHtml(m.notes)}</td>
        <td style="color:${m.qtyDelta >= 0 ? 'var(--success)' : 'var(--danger)'};font-weight:bold;">${m.qtyDelta >= 0 ? '+' : ''}${fmtNum(m.qtyDelta)}</td>
        <td>${fmtNum(m.balanceAfter)}</td>
      </tr>`).join('') || '<tr><td colspan="4" style="text-align:center;">لا توجد حركات</td></tr>';
    document.getElementById('modalSheet').innerHTML = `
      <div class="modal-head"><strong>سجل حركات المخزون</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <table class="data-table"><thead><tr><th>الصنف</th><th>البيان</th><th>التغير</th><th>الرصيد</th></tr></thead><tbody>${rows}</tbody></table>`;
    openModal();
  }

  return { renderDashboard, renderInvoicesHub, openInvoiceEditor, openInvoicePaperModal, renderInventory };
})();
