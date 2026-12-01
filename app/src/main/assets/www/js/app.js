(function () {
  window.openModal = () => document.getElementById('modalBackdrop').classList.add('open');
  window.closeModal = () => document.getElementById('modalBackdrop').classList.remove('open');

  let currentPage = 'dashboard';
  let accountTab = 'CUSTOMER';
  let noteAutoTimer = null;

  const AppRouter = {
    async go(page, opts) {
      currentPage = page;
      document.getElementById('overflowDropdown').classList.remove('open');
      document.querySelectorAll('.nav-btn').forEach(b => b.classList.toggle('active', b.dataset.page === page));
      const root = document.getElementById('appRoot');
      try {
        if (page === 'dashboard') await ViewsCore.renderDashboard(root);
        else if (page === 'invoices') await ViewsCore.renderInvoicesHub(root, opts);
        else if (page === 'inventory') await ViewsCore.renderInventory(root);
        else if (page === 'accounts') await renderAccounts(root);
        else if (page === 'reports') await renderReports(root);
        else if (page === 'vouchers') await renderVouchers(root);
        else if (page === 'finance') await renderFinance(root);
        else if (page === 'notes') await renderNotes(root);
        else if (page === 'settings') await renderSettings(root);
        else if (page === 'backup') await renderBackup(root);
      } catch (e) {
        root.innerHTML = `<div class="panel" style="color:var(--danger)">خطأ: ${escHtml(e.message)}</div>`;
      }
    },
    refresh() { this.go(currentPage); },
    handleQuickAction(qa) {
      const root = document.getElementById('appRoot');
      if (qa === 'inv_free_sale') ViewsCore.openInvoiceEditor(root, 'FREE', 'SALE', null);
      else if (qa === 'inv_free_purchase') ViewsCore.openInvoiceEditor(root, 'FREE', 'PURCHASE', null);
      else if (qa === 'add_customer') openPartyModal('CUSTOMER', null, () => this.refresh());
      else if (qa === 'add_supplier') openPartyModal('SUPPLIER', null, () => this.refresh());
      else if (qa === 'cust_tx' || qa === 'receipt_voucher') openVoucherModal('RECEIPT', 'CUSTOMER', () => this.refresh());
      else if (qa === 'supp_tx' || qa === 'payment_voucher') openVoucherModal('PAYMENT', 'SUPPLIER', () => this.refresh());
      else if (qa === 'add_expense') openFinanceModal('EXPENSE', () => this.refresh());
    }
  };
  window.AppRouter = AppRouter;

  window.handleAppBack = function () {
    const backdrop = document.getElementById('modalBackdrop');
    if (backdrop && backdrop.classList.contains('open')) { closeModal(); return true; }
    if (typeof window.__invoiceEditorBack === 'function') return window.__invoiceEditorBack() === true;
    const hasDraft = (() => {
      try { return Object.keys(localStorage).some(k => k.indexOf('alazzi.free-invoice.draft.v2.') === 0); }
      catch (_) { return false; }
    })();
    document.getElementById('modalSheet').innerHTML = `
      <div class="modal-head"><strong>تأكيد الخروج</strong><span style="font-size:24px">↩</span></div>
      <div style="padding:10px 4px 16px;text-align:center">
        <div style="font-size:16px;font-weight:800;margin-bottom:6px">هل تريد الخروج من التطبيق؟</div>
        <div style="color:var(--muted);font-size:13px">${hasDraft ? 'توجد مسودة فاتورة محفوظة تلقائياً، ويمكنك استعادتها عند العودة.' : 'سيتم إغلاق التطبيق بأمان.'}</div>
      </div>
      <div class="form-row">
        <button class="btn btn-primary" style="flex:1" id="btnStayApp">متابعة العمل</button>
        <button class="btn btn-danger" style="flex:1" id="btnConfirmExit">خروج</button>
      </div>`;
    openModal();
    document.getElementById('btnStayApp').onclick = closeModal;
    document.getElementById('btnConfirmExit').onclick = () => {
      closeModal();
      if (window.AndroidAppExit && typeof window.AndroidAppExit.exit === 'function') window.AndroidAppExit.exit();
      else window.close();
    };
    return true;
  };

  async function renderAccounts(root, searchQuery = '') {
    const res = await NativeAPI.call('listParties', { partyType: accountTab, query: searchQuery });
    const rowsHtml = (res.items || []).map(p => `
      <tr class="compact-row js-party-row" data-id="${p.id}">
        <td><strong>${escHtml(p.name)}</strong><br><small style="color:var(--muted)">${escHtml(p.phone || '-')}</small></td>
        <td style="font-weight:bold;color:${p.balance > 0 ? 'var(--danger)' : 'var(--success)'}">${fmtNum(p.balance)}</td>
        <td>
          <button class="btn btn-sm btn-outline js-stmt" data-id="${p.id}">كشف</button>
          <button class="btn btn-sm btn-outline js-act" data-id="${p.id}">⋮</button>
        </td>
      </tr>`).join('') || '<tr><td colspan="3" style="text-align:center;color:var(--muted)">لا توجد سجلات</td></tr>';

    root.innerHTML = `
      <div class="tabs">
        <button class="tab-btn ${accountTab === 'CUSTOMER' ? 'active' : ''}" id="tabCust">العملاء</button>
        <button class="tab-btn ${accountTab === 'SUPPLIER' ? 'active' : ''}" id="tabSupp">الموردون</button>
      </div>
      <div class="panel" style="display:flex;gap:6px;">
        <input class="input" id="partySearch" placeholder="بحث بالاسم أو الهاتف..." value="${escHtml(searchQuery)}" />
        <button class="btn btn-primary" id="btnAddParty">+ إضافة</button>
      </div>
      <div class="panel">
        <table class="data-table">
          <thead><tr><th>الاسم / الهاتف</th><th>الرصيد</th><th>إجراء</th></tr></thead>
          <tbody>${rowsHtml}</tbody>
        </table>
      </div>`;

    document.getElementById('tabCust').onclick = () => { accountTab = 'CUSTOMER'; renderAccounts(root); };
    document.getElementById('tabSupp').onclick = () => { accountTab = 'SUPPLIER'; renderAccounts(root); };
    document.getElementById('btnAddParty').onclick = () => openPartyModal(accountTab, null, () => renderAccounts(root));
    const searchEl = document.getElementById('partySearch');
    searchEl.oninput = () => renderAccounts(root, searchEl.value);

    root.querySelectorAll('.js-stmt').forEach(b => {
      b.onclick = () => openStatementModal(accountTab, Number(b.dataset.id));
    });
    const showPartyActions = (partyId) => {
      const p = res.items.find(x => x.id === partyId);
      if (!p) return;
      document.getElementById('modalSheet').innerHTML = `
        <div class="modal-head"><strong>${escHtml(p.name)}</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
        <div style="display:flex;flex-direction:column;gap:6px;">
          <button class="btn btn-outline" id="actEdit">✏️ تعديل البيانات</button>
          <button class="btn btn-outline" id="actStmt">📄 كشف الحساب</button>
          <button class="btn btn-outline" id="actPrint">🖨️ طباعة الكشف</button>
          <button class="btn btn-outline" id="actShare">📤 مشاركة واتساب / PDF</button>
          <button class="btn btn-danger" id="actDel">🗑️ حذف</button>
        </div>`;
      openModal();
      document.getElementById('actEdit').onclick = () => openPartyModal(accountTab, p, () => renderAccounts(root));
      document.getElementById('actStmt').onclick = () => openStatementModal(accountTab, p.id);
      document.getElementById('actPrint').onclick = () => NativeAPI.call('printOrShareStatement', { partyType: accountTab, partyId: p.id, fromMs: 0, toMs: Date.now() + 86400000, mode: 'PRINT' }).then(() => showToast('تم الإرسال للطابعة')).catch(e => showToast(e.message));
      document.getElementById('actShare').onclick = () => NativeAPI.call('printOrShareStatement', { partyType: accountTab, partyId: p.id, fromMs: 0, toMs: Date.now() + 86400000, mode: 'WHATSAPP' }).catch(e => showToast(e.message));
      document.getElementById('actDel').onclick = async () => {
        try {
          const r = await NativeAPI.call('deleteParty', { partyType: accountTab, id: p.id });
          closeModal();
          showToast(r.archived ? 'تمت الأرشفة لوجود حركات مالية مرتبطة' : 'تم الحذف نهائياً');
          renderAccounts(root);
        } catch (e) { showToast(e.message); }
      };
    };

    root.querySelectorAll('.js-act').forEach(b => { b.onclick = () => showPartyActions(Number(b.dataset.id)); });
    root.querySelectorAll('.js-party-row').forEach(tr => {
      let timer;
      tr.ontouchstart = () => { timer = setTimeout(() => showPartyActions(Number(tr.dataset.id)), 550); };
      tr.ontouchend = tr.ontouchmove = () => clearTimeout(timer);
      tr.oncontextmenu = (e) => { e.preventDefault(); showPartyActions(Number(tr.dataset.id)); };
    });
  }

  function openPartyModal(partyType, party, onSaved) {
    const label = partyType === 'CUSTOMER' ? 'العميل' : 'المورد';
    document.getElementById('modalSheet').innerHTML = `
      <div class="modal-head"><strong>${party ? 'تعديل' : 'إضافة'} ${label}</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <div class="field" style="margin-bottom:6px;"><label>الاسم</label><input class="input" id="ptName" value="${escHtml(party?.name || '')}" /></div>
      <div class="form-row">
        <div class="field"><label>رقم الهاتف</label><input class="input" id="ptPhone" inputmode="tel" value="${escHtml(party?.phone || '')}" /></div>
        <div class="field"><label>الرصيد الافتتاحي</label><input class="input" id="ptOpen" inputmode="decimal" value="${party?.openingBalance || 0}" /></div>
      </div>
      <div class="field" style="margin-bottom:6px;"><label>العنوان</label><input class="input" id="ptAddr" value="${escHtml(party?.address || '')}" /></div>
      <div class="field" style="margin-bottom:8px;"><label>ملاحظات</label><input class="input" id="ptNotes" value="${escHtml(party?.notes || '')}" /></div>
      <button class="btn btn-primary" style="width:100%;" id="btnSavePt">حفظ</button>`;
    openModal();
    document.getElementById('btnSavePt').onclick = async () => {
      try {
        await NativeAPI.call('saveParty', {
          partyType, id: party?.id || null,
          name: document.getElementById('ptName').value,
          phone: toEnglishDigits(document.getElementById('ptPhone').value),
          address: document.getElementById('ptAddr').value,
          openingBalance: toEnglishDigits(document.getElementById('ptOpen').value || '0'),
          notes: document.getElementById('ptNotes').value
        });
        closeModal();
        showToast('تم الحفظ بنجاح');
        onSaved();
      } catch (e) { showToast(e.message); }
    };
  }

  async function openStatementModal(partyType, partyId) {
    const d = await NativeAPI.call('getStatement', { partyType, partyId, fromMs: 0, toMs: Date.now() + 86400000 });
    const rows = (d.rows || []).map(r => `
      <tr>
        <td>${new Date(r.transactionDate).toLocaleDateString('en-CA')}</td>
        <td>${escHtml(r.description)}</td>
        <td>${r.debit > 0 ? fmtNum(r.debit) : '-'}</td>
        <td>${r.credit > 0 ? fmtNum(r.credit) : '-'}</td>
        <td style="font-weight:bold;">${fmtNum(r.runningBalance)}</td>
      </tr>`).join('') || '<tr><td colspan="5" style="text-align:center;">لا توجد حركات</td></tr>';
    document.getElementById('modalSheet').innerHTML = `
      <div class="modal-head"><strong>كشف حساب: ${escHtml(d.party.name)}</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <div class="panel" style="display:flex;justify-content:space-between;background:var(--primary-light);">
        <span>الافتتاحي: <strong>${fmtNum(d.openingBalance)}</strong></span>
        <span>الرصيد النهائي: <strong>${fmtNum(d.currentBalance)}</strong></span>
      </div>
      <table class="data-table"><thead><tr><th>التاريخ</th><th>البيان</th><th>مدين</th><th>دائن</th><th>الرصيد</th></tr></thead><tbody>${rows}</tbody></table>
      <div class="form-row" style="margin-top:8px;">
        <button class="btn btn-primary" style="flex:1" id="stPrint">🖨️ طباعة</button>
        <button class="btn btn-outline" style="flex:1" id="stPdf">📄 PDF</button>
        <button class="btn btn-outline" style="flex:1" id="stWa">💬 واتساب</button>
      </div>`;
    openModal();
    const run = (mode) => NativeAPI.call('printOrShareStatement', { partyType, partyId, fromMs: 0, toMs: Date.now() + 86400000, mode }).catch(e => showToast(e.message));
    document.getElementById('stPrint').onclick = () => run('PRINT').then(() => showToast('تم الإرسال للطابعة'));
    document.getElementById('stPdf').onclick = () => run('PDF');
    document.getElementById('stWa').onclick = () => run('WHATSAPP');
  }

  async function renderVouchers(root) {
    const res = await NativeAPI.call('listVouchers', { fromMs: 0, toMs: Date.now() + 86400000 });
    const rows = (res.items || []).map(v => `
      <tr>
        <td>#${v.voucherNumber}</td>
        <td>${escHtml(v.voucherTypeLabel)}</td>
        <td>${escHtml(v.partyName)}</td>
        <td style="font-weight:bold;">${fmtNum(v.amount)}</td>
        <td>
          <button class="btn btn-sm btn-outline js-vp" data-id="${v.id}">🖨️</button>
          <button class="btn btn-sm btn-outline js-vs" data-id="${v.id}">PDF</button>
          <button class="btn btn-sm btn-danger js-vd" data-id="${v.id}">✕</button>
        </td>
      </tr>`).join('') || '<tr><td colspan="5" style="text-align:center;">لا توجد سندات</td></tr>';
    root.innerHTML = `
      <div class="panel" style="display:flex;justify-content:space-between;align-items:center;">
        <strong>السندات المالية</strong>
        <button class="btn btn-primary" id="btnNewVoucher">+ سند جديد</button>
      </div>
      <div class="panel"><table class="data-table"><thead><tr><th>رقم</th><th>النوع</th><th>الطرف</th><th>المبلغ</th><th>إجراء</th></tr></thead><tbody>${rows}</tbody></table></div>`;
    document.getElementById('btnNewVoucher').onclick = () => openVoucherModal('RECEIPT', 'CUSTOMER', () => renderVouchers(root));
    root.querySelectorAll('.js-vp').forEach(b => b.onclick = () => NativeAPI.call('printOrShareVoucher', { voucherId: Number(b.dataset.id), mode: 'PRINT' }).then(() => showToast('تمت الطباعة')).catch(e => showToast(e.message)));
    root.querySelectorAll('.js-vs').forEach(b => b.onclick = () => NativeAPI.call('printOrShareVoucher', { voucherId: Number(b.dataset.id), mode: 'PDF' }).catch(e => showToast(e.message)));
    root.querySelectorAll('.js-vd').forEach(b => b.onclick = async () => {
      await NativeAPI.call('deleteVoucher', { voucherId: Number(b.dataset.id) });
      showToast('تم عكس وحذف السند');
      renderVouchers(root);
    });
  }

  async function openVoucherModal(defaultType, defaultPartyType, onSaved) {
    const [custs, supps] = await Promise.all([
      NativeAPI.call('listParties', { partyType: 'CUSTOMER', query: '' }),
      NativeAPI.call('listParties', { partyType: 'SUPPLIER', query: '' })
    ]);
    const sheet = document.getElementById('modalSheet');
    sheet.innerHTML = `
      <div class="modal-head"><strong>إنشاء سند جديد</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <div class="form-row">
        <div class="field"><label>نوع السند</label>
          <select class="input" id="vType">
            <option value="RECEIPT" ${defaultType === 'RECEIPT' ? 'selected' : ''}>سند قبض</option>
            <option value="PAYMENT" ${defaultType === 'PAYMENT' ? 'selected' : ''}>سند صرف</option>
            <option value="DELIVERY">سند تسليم</option>
            <option value="DEDUCTION">سند خصم</option>
            <option value="ADJUSTMENT">سند تسوية</option>
          </select>
        </div>
        <div class="field"><label>نوع الحساب</label>
          <select class="input" id="vPartyType">
            <option value="CUSTOMER" ${defaultPartyType === 'CUSTOMER' ? 'selected' : ''}>عميل</option>
            <option value="SUPPLIER" ${defaultPartyType === 'SUPPLIER' ? 'selected' : ''}>مورد</option>
          </select>
        </div>
      </div>
      <div class="field" style="margin-bottom:6px;"><label>الحساب</label><select class="input" id="vPartyId"></select></div>
      <div class="form-row">
        <div class="field"><label>المبلغ</label><input class="input" id="vAmt" inputmode="decimal" /></div>
        <div class="field"><label>طريقة الدفع</label><input class="input" id="vMethod" value="نقدي" /></div>
      </div>
      <div class="field" style="margin-bottom:8px;"><label>البيان</label><input class="input" id="vDesc" placeholder="دفعة من الحساب" /></div>
      <button class="btn btn-primary" style="width:100%;" id="btnSaveV">حفظ السند</button>`;
    const fillParties = () => {
      const list = document.getElementById('vPartyType').value === 'CUSTOMER' ? custs.items : supps.items;
      document.getElementById('vPartyId').innerHTML = (list || []).map(p => `<option value="${p.id}">${escHtml(p.name)} (رصيد: ${fmtNum(p.balance)})</option>`).join('');
    };
    fillParties();
    document.getElementById('vPartyType').onchange = fillParties;
    openModal();
    document.getElementById('btnSaveV').onclick = async () => {
      try {
        await NativeAPI.call('saveVoucher', {
          voucherType: document.getElementById('vType').value,
          partyType: document.getElementById('vPartyType').value,
          partyId: Number(document.getElementById('vPartyId').value),
          amount: toEnglishDigits(document.getElementById('vAmt').value),
          paymentMethod: document.getElementById('vMethod').value,
          description: document.getElementById('vDesc').value
        });
        closeModal();
        showToast('تم حفظ السند وترحيله');
        onSaved();
      } catch (e) { showToast(e.message); }
    };
  }

  let finKind = 'EXPENSE';
  async function renderFinance(root) {
    const res = await NativeAPI.call('listFinance', { kind: finKind, fromMs: 0, toMs: Date.now() + 86400000 });
    const rows = (res.items || []).map(it => `
      <tr>
        <td><strong>${escHtml(it.category)}</strong><br><small>${escHtml(it.description)}</small></td>
        <td><strong>${fmtNum(it.amount)}</strong></td>
        <td>
          ${finKind === 'EXPENSE' ? `<button class="btn btn-sm btn-outline js-fp" data-id="${it.id}">🖨️</button>` : ''}
          <button class="btn btn-sm btn-danger js-fd" data-id="${it.id}">✕</button>
        </td>
      </tr>`).join('') || '<tr><td colspan="3" style="text-align:center;">لا توجد قيود</td></tr>';
    root.innerHTML = `
      <div class="tabs">
        <button class="tab-btn ${finKind === 'EXPENSE' ? 'active' : ''}" id="tabExp">المصروفات</button>
        <button class="tab-btn ${finKind === 'INCOME' ? 'active' : ''}" id="tabInc">الإيرادات الأخرى</button>
      </div>
      <div class="panel" style="display:flex;justify-content:space-between;align-items:center;">
        <strong>${finKind === 'EXPENSE' ? 'سجل المصروفات' : 'سجل الإيرادات'}</strong>
        <button class="btn btn-primary" id="btnAddFin">+ إضافة</button>
      </div>
      <div class="panel"><table class="data-table"><thead><tr><th>الفئة / البيان</th><th>المبلغ</th><th>إجراء</th></tr></thead><tbody>${rows}</tbody></table></div>`;
    document.getElementById('tabExp').onclick = () => { finKind = 'EXPENSE'; renderFinance(root); };
    document.getElementById('tabInc').onclick = () => { finKind = 'INCOME'; renderFinance(root); };
    document.getElementById('btnAddFin').onclick = () => openFinanceModal(finKind, () => renderFinance(root));
    root.querySelectorAll('.js-fp').forEach(b => b.onclick = () => NativeAPI.call('printOrShareExpense', { id: Number(b.dataset.id), mode: 'PRINT' }).then(() => showToast('تمت الطباعة')).catch(e => showToast(e.message)));
    root.querySelectorAll('.js-fd').forEach(b => b.onclick = async () => { await NativeAPI.call('deleteFinance', { kind: finKind, id: Number(b.dataset.id) }); renderFinance(root); });
  }

  function openFinanceModal(kind, onSaved) {
    const cats = kind === 'EXPENSE'
      ? ['إيجار', 'كهرباء', 'رواتب', 'نقل ومواصلات', 'صيانة', 'متفرقات']
      : ['إيرادات متنوعة', 'عمولات', 'إيجار فرعي', 'متفرقات'];
    document.getElementById('modalSheet').innerHTML = `
      <div class="modal-head"><strong>إضافة ${kind === 'EXPENSE' ? 'مصروف' : 'إيراد'}</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>
      <div class="field" style="margin-bottom:6px;"><label>الفئة</label><select class="input" id="fCat">${cats.map(c => `<option>${c}</option>`).join('')}</select></div>
      <div class="form-row">
        <div class="field"><label>المبلغ</label><input class="input" id="fAmt" inputmode="decimal" /></div>
        <div class="field"><label>طريقة الدفع</label><input class="input" id="fMethod" value="نقدي" /></div>
      </div>
      <div class="field" style="margin-bottom:6px;"><label>البيان</label><input class="input" id="fDesc" /></div>
      <div class="field" style="margin-bottom:8px;"><label>ملاحظات</label><input class="input" id="fNotes" /></div>
      <button class="btn btn-primary" style="width:100%;" id="btnSaveFin">حفظ</button>`;
    openModal();
    document.getElementById('btnSaveFin').onclick = async () => {
      try {
        await NativeAPI.call('saveFinance', {
          kind, category: document.getElementById('fCat').value,
          amount: toEnglishDigits(document.getElementById('fAmt').value),
          paymentMethod: document.getElementById('fMethod').value,
          description: document.getElementById('fDesc').value,
          notes: document.getElementById('fNotes').value
        });
        closeModal();
        showToast('تم الحفظ');
        onSaved();
      } catch (e) { showToast(e.message); }
    };
  }

  let reportRange = 'TODAY';
  async function renderReports(root) {
    const now = new Date();
    let fromMs = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
    let toMs = Date.now() + 86400000;
    if (reportRange === 'WEEK') fromMs -= 7 * 86400000;
    else if (reportRange === 'MONTH') fromMs = new Date(now.getFullYear(), now.getMonth(), 1).getTime();

    const d = await NativeAPI.call('getReport', { fromMs, toMs });
    const r = d.report;
    root.innerHTML = `
      <div class="tabs">
        <button class="tab-btn ${reportRange === 'TODAY' ? 'active' : ''}" data-rr="TODAY">اليوم</button>
        <button class="tab-btn ${reportRange === 'WEEK' ? 'active' : ''}" data-rr="WEEK">هذا الأسبوع</button>
        <button class="tab-btn ${reportRange === 'MONTH' ? 'active' : ''}" data-rr="MONTH">هذا الشهر</button>
      </div>
      <div class="panel">
        <div class="panel-title"><span>ملخص التقارير (فصل تام بين الأصناف والحرة)</span></div>
        <table class="data-table">
          <tr><td>مبيعات الأصناف</td><td><strong>${fmtNum(r.itemSalesTotal)}</strong></td></tr>
          <tr><td>المبيعات الحرة</td><td><strong>${fmtNum(r.freeSalesTotal)}</strong></td></tr>
          <tr><td>مشتريات الأصناف</td><td><strong>${fmtNum(r.itemPurchasesTotal)}</strong></td></tr>
          <tr><td>المشتريات الحرة</td><td><strong>${fmtNum(r.freePurchasesTotal)}</strong></td></tr>
          <tr><td>التحصيلات النقدية (سندات القبض)</td><td><strong>${fmtNum(r.cashReceipts)}</strong></td></tr>
          <tr><td>المدفوعات النقدية (سندات الصرف)</td><td><strong>${fmtNum(r.cashPayments)}</strong></td></tr>
          <tr><td>المصروفات</td><td><strong>${fmtNum(r.totalExpenses)}</strong></td></tr>
          <tr><td>الإيرادات الأخرى</td><td><strong>${fmtNum(r.totalOtherIncome)}</strong></td></tr>
          <tr><td>مجمل ربح الأصناف (بتكلفة فعلية)</td><td><strong>${r.hasValidProfitCost ? fmtNum(r.itemGrossProfit) : 'لا تتوفر تكلفة مخزون بعد'}</strong></td></tr>
        </table>
        <div class="form-row" style="margin-top:8px;">
          <button class="btn btn-primary" style="flex:1" id="repPrint">🖨️ طباعة التقرير</button>
          <button class="btn btn-outline" style="flex:1" id="repPdf">📄 تصدير PDF</button>
        </div>
      </div>`;
    root.querySelectorAll('[data-rr]').forEach(b => b.onclick = () => { reportRange = b.dataset.rr; renderReports(root); });
    document.getElementById('repPrint').onclick = () => NativeAPI.call('printOrShareReport', { fromMs, toMs, mode: 'PRINT' }).then(() => showToast('تم الإرسال للطابعة')).catch(e => showToast(e.message));
    document.getElementById('repPdf').onclick = () => NativeAPI.call('printOrShareReport', { fromMs, toMs, mode: 'PDF' }).catch(e => showToast(e.message));
  }

  async function renderNotes(root) {
    const d = await NativeAPI.call('getNotesState');
    const draft = d.draft || { title: '', content: '' };
    root.innerHTML = `
      <div class="panel" style="display:flex;justify-content:space-between;align-items:center;">
        <strong>الملاحظات (حفظ تلقائي للمسودة)</strong>
        <button class="btn btn-sm btn-outline" id="btnNotesHistory">📜 سجل الملاحظات (${(d.history || []).length})</button>
      </div>
      <div class="panel">
        <div class="field" style="margin-bottom:6px;"><label>العنوان</label><input class="input" id="nTitle" value="${escHtml(draft.title)}" placeholder="عنوان الملاحظة..." /></div>
        <div class="field" style="margin-bottom:8px;"><label>المحتوى</label><textarea class="input" id="nContent" rows="7" placeholder="اكتب ملاحظتك هنا...">${escHtml(draft.content)}</textarea></div>
        <div class="form-row">
          <button class="btn btn-primary" style="flex:1" id="btnCommitNote">حفظ في السجل</button>
        </div>
      </div>`;

    const autoSave = () => {
      clearTimeout(noteAutoTimer);
      noteAutoTimer = setTimeout(() => {
        NativeAPI.call('saveNoteDraft', {
          title: document.getElementById('nTitle')?.value || '',
          content: document.getElementById('nContent')?.value || ''
        }).catch(() => {});
      }, 450);
    };
    document.getElementById('nTitle').oninput = autoSave;
    document.getElementById('nContent').oninput = autoSave;
    document.getElementById('btnCommitNote').onclick = async () => {
      await NativeAPI.call('commitNote', {
        title: document.getElementById('nTitle').value || 'ملاحظة',
        content: document.getElementById('nContent').value
      });
      showToast('تم حفظ الملاحظة في السجل');
      renderNotes(root);
    };
    document.getElementById('btnNotesHistory').onclick = () => {
      const rows = (d.history || []).map(n => `
        <div class="panel" style="margin-bottom:6px;">
          <div style="display:flex;justify-content:space-between;align-items:center;">
            <strong>${escHtml(n.title)}</strong>
            <div style="display:flex;gap:4px;">
              <button class="btn btn-sm btn-outline js-np" data-id="${n.id}">🖨️</button>
              <button class="btn btn-sm btn-outline js-ns" data-id="${n.id}">مشاركة</button>
              <button class="btn btn-sm btn-danger js-nd" data-id="${n.id}">✕</button>
            </div>
          </div>
          <div style="white-space:pre-wrap;font-size:12.5px;margin-top:4px;">${escHtml(n.content)}</div>
        </div>`).join('') || '<div class="panel">السجل فارغ</div>';
      document.getElementById('modalSheet').innerHTML = `<div class="modal-head"><strong>سجل الملاحظات</strong><button class="btn btn-sm btn-outline" onclick="closeModal()">إغلاق</button></div>${rows}`;
      openModal();
      document.querySelectorAll('.js-np').forEach(b => b.onclick = () => NativeAPI.call('printOrShareNote', { id: Number(b.dataset.id), mode: 'PRINT' }).then(() => showToast('تمت الطباعة')).catch(e => showToast(e.message)));
      document.querySelectorAll('.js-ns').forEach(b => b.onclick = () => NativeAPI.call('printOrShareNote', { id: Number(b.dataset.id), mode: 'PNG' }).catch(e => showToast(e.message)));
      document.querySelectorAll('.js-nd').forEach(b => b.onclick = async () => { await NativeAPI.call('deleteNote', { id: Number(b.dataset.id) }); closeModal(); renderNotes(root); });
    };
  }

  async function renderSettings(root) {
    const d = await NativeAPI.call('getSettings');
    const st = d.settings || {};
    const printers = ['<option value="">-- اختر طابعة بلوتوث مقترنة --</option>'].concat((d.pairedPrinters || []).map(p =>
      `<option value="${escHtml(p.address)}" ${st.default_printer_mac === p.address ? 'selected' : ''}>${escHtml(p.name)} (${escHtml(p.address)})</option>`
    )).join('');

    root.innerHTML = `
      <div class="panel">
        <div class="panel-title"><span>إعدادات المنشأة والطابعة الحرارية</span></div>
        <div class="form-row">
          <div class="field"><label>اسم المحل</label><input class="input" id="sBiz" value="${escHtml(st.business_name || 'بقالة العزي')}" /></div>
          <div class="field"><label>رقم الهاتف</label><input class="input" id="sPhone" value="${escHtml(st.business_phone || '776425052')}" /></div>
        </div>
        <div class="field" style="margin-bottom:6px;"><label>الطابعة الافتراضية (Bluetooth)</label><select class="input" id="sPrinter">${printers}</select></div>
        <div class="form-row">
          <div class="field"><label>عرض الورق</label>
            <select class="input" id="sWidth">
              <option value="80" ${st.printer_width === '80' ? 'selected' : ''}>80mm</option>
              <option value="58" ${st.printer_width === '58' ? 'selected' : ''}>58mm</option>
            </select>
          </div>
          <div class="field"><label>كثافة الطباعة</label>
            <select class="input" id="sDensity">
              <option value="1" ${st.print_density === '1' ? 'selected' : ''}>خفيف</option>
              <option value="2" ${st.print_density === '2' ? 'selected' : ''}>متوسط</option>
              <option value="3" ${st.print_density === '3' ? 'selected' : ''}>داكن</option>
            </select>
          </div>
          <div class="field"><label>عدد النسخ</label><input class="input" id="sCopies" inputmode="numeric" value="${escHtml(st.print_copies || '1')}" /></div>
        </div>
        <div class="form-row" style="margin-top:8px;">
          <button class="btn btn-primary" style="flex:1" id="btnSaveSet">حفظ الإعدادات</button>
          <button class="btn btn-outline" id="btnTestPrint">اختبار الاتصال</button>
        </div>
      </div>`;

    document.getElementById('btnSaveSet').onclick = async () => {
      const sel = document.getElementById('sPrinter');
      await NativeAPI.call('saveSettings', {
        business_name: document.getElementById('sBiz').value,
        business_phone: toEnglishDigits(document.getElementById('sPhone').value),
        default_printer_mac: sel.value,
        default_printer_name: sel.options[sel.selectedIndex]?.text || '',
        printer_width: document.getElementById('sWidth').value,
        print_density: document.getElementById('sDensity').value,
        print_copies: toEnglishDigits(document.getElementById('sCopies').value || '1'),
        print_cut: 'true'
      });
      showToast('تم حفظ الإعدادات');
      AppRouter.refresh();
    };
    document.getElementById('btnTestPrint').onclick = async () => {
      try {
        await NativeAPI.call('testPrinter', { macAddress: document.getElementById('sPrinter').value });
        showToast('الاتصال بالطابعة ناجح');
      } catch (e) { showToast(e.message); }
    };
  }

  async function renderBackup(root) {
    const res = await NativeAPI.call('listBackups');
    const rows = (res.items || []).map(b => `
      <tr>
        <td>${escHtml(b.fileName)}</td>
        <td>${b.isEncrypted ? 'مشفر AES' : 'قياسي'}</td>
        <td>${new Date(b.createdAt).toLocaleString('en-CA')}</td>
      </tr>`).join('') || '<tr><td colspan="3" style="text-align:center;">لا توجد نسخ مسجلة</td></tr>';

    root.innerHTML = `
      <div class="panel">
        <div class="panel-title"><span>النسخ الاحتياطي والاستعادة الآمنة</span></div>
        <div class="field" style="margin-bottom:8px;">
          <label>كلمة مرور التشفير (اختياري — يُنصح بها لحماية النسخة)</label>
          <input class="input" id="bkPass" type="password" placeholder="اتركه فارغاً للنسخ بدون كلمة مرور" />
        </div>
        <div class="form-row">
          <button class="btn btn-primary" style="flex:1" id="btnCreateBk">💾 إنشاء وحفظ نسخة احتياطية</button>
          <button class="btn btn-danger" style="flex:1" id="btnRestoreBk">♻️ استعادة من ملف</button>
        </div>
      </div>
      <div class="panel">
        <div class="panel-title"><span>سجل النسخ الاحتياطي</span></div>
        <table class="data-table"><thead><tr><th>الملف</th><th>التشفير</th><th>التاريخ</th></tr></thead><tbody>${rows}</tbody></table>
      </div>`;

    document.getElementById('btnCreateBk').onclick = () =>
      NativeAPI.call('requestCreateBackup', { password: document.getElementById('bkPass').value }).catch(e => showToast(e.message));
    document.getElementById('btnRestoreBk').onclick = () => {
      if (!confirm('سيتم التحقق من النسخة وأخذ نسخة أمان لبياناتك الحالية قبل الاستعادة. هل تريد المتابعة؟')) return;
      NativeAPI.call('requestRestoreBackup', { password: document.getElementById('bkPass').value }).catch(e => showToast(e.message));
    };
  }

  // Bind navigation & overflow menu on startup
  document.addEventListener('DOMContentLoaded', () => {
    document.querySelectorAll('#bottomNav .nav-btn').forEach(btn => {
      btn.onclick = () => AppRouter.go(btn.dataset.page);
    });
    const drop = document.getElementById('overflowDropdown');
    document.getElementById('btnOverflowMenu').onclick = (e) => {
      e.stopPropagation();
      drop.classList.toggle('open');
    };
    drop.querySelectorAll('.menu-item').forEach(item => {
      item.onclick = () => AppRouter.go(item.dataset.page);
    });
    document.addEventListener('click', () => drop.classList.remove('open'));
    document.getElementById('modalBackdrop').onclick = (e) => {
      if (e.target.id === 'modalBackdrop') closeModal();
    };
    AppRouter.go('invoices');
  });
})();
