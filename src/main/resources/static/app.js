(() => {
    const state = {
        selectedFile: null,
        history: [],
        currentDetail: null,
        filter: 'all',
        uploading: false
    };

    const els = {
        uploadForm: document.getElementById('uploadForm'),
        dropZone: document.getElementById('dropZone'),
        csvFileInput: document.getElementById('csvFileInput'),
        selectedFileName: document.getElementById('selectedFileName'),
        deduplicateWithHistory: document.getElementById('deduplicateWithHistory'),
        uploadBtn: document.getElementById('uploadBtn'),
        loadingBanner: document.getElementById('loadingBanner'),
        errorBanner: document.getElementById('errorBanner'),
        errorMessage: document.getElementById('errorMessage'),
        closeErrorBtn: document.getElementById('closeErrorBtn'),
        refreshHistoryBtn: document.getElementById('refreshHistoryBtn'),
        historyEmpty: document.getElementById('historyEmpty'),
        historyList: document.getElementById('historyList'),
        noSelectionState: document.getElementById('noSelectionState'),
        resultPanel: document.getElementById('resultPanel'),
        detailFileName: document.getElementById('detailFileName'),
        detailUploadedAt: document.getElementById('detailUploadedAt'),
        downloadValidLink: document.getElementById('downloadValidLink'),
        downloadInvalidLink: document.getElementById('downloadInvalidLink'),
        statTotal: document.getElementById('statTotal'),
        statValid: document.getElementById('statValid'),
        statInvalid: document.getElementById('statInvalid'),
        filterButtons: document.querySelectorAll('.filter-btn'),
        filterCountAll: document.getElementById('filterCountAll'),
        filterCountValid: document.getElementById('filterCountValid'),
        filterCountInvalid: document.getElementById('filterCountInvalid'),
        resultTableBody: document.getElementById('resultTableBody'),
        tableEmptyHint: document.getElementById('tableEmptyHint')
    };

    function escapeHtml(text) {
        return String(text ?? '')
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function showError(message) {
        els.errorMessage.textContent = message || '处理失败，请检查文件后重试';
        els.errorBanner.classList.remove('hidden');
    }

    function hideError() {
        els.errorBanner.classList.add('hidden');
        els.errorMessage.textContent = '';
    }

    function setUploading(isUploading) {
        state.uploading = isUploading;
        els.uploadBtn.disabled = isUploading || !state.selectedFile;
        els.csvFileInput.disabled = isUploading;
        els.deduplicateWithHistory.disabled = isUploading;
        els.loadingBanner.classList.toggle('hidden', !isUploading);
    }

    function setSelectedFile(file) {
        state.selectedFile = file || null;
        if (state.selectedFile) {
            els.selectedFileName.textContent = `已选择：${state.selectedFile.name}`;
            els.uploadBtn.disabled = state.uploading;
            hideError();
        } else {
            els.selectedFileName.textContent = '点击选择文件或拖拽 CSV 到此处';
            els.uploadBtn.disabled = true;
        }
    }

    async function extractErrorMessage(response) {
        try {
            const data = await response.json();
            if (data && data.message) {
                return data.message;
            }
        } catch (_) {
            // Fall back to status text
        }
        return `请求失败（HTTP ${response.status}）`;
    }

    async function loadHistory(autoSelectFirst = false) {
        try {
            const response = await fetch('/api/uploads');
            if (!response.ok) {
                throw new Error(await extractErrorMessage(response));
            }
            state.history = await response.json();
            renderHistory();

            if (autoSelectFirst && state.history.length > 0 && !state.currentDetail) {
                await openHistoryDetail(state.history[0].id);
            }
        } catch (err) {
            showError(err.message || '加载历史记录失败');
        }
    }

    async function openHistoryDetail(uploadId) {
        hideError();
        try {
            const response = await fetch(`/api/uploads/${encodeURIComponent(uploadId)}`);
            if (!response.ok) {
                throw new Error(await extractErrorMessage(response));
            }
            const detail = await response.json();
            state.currentDetail = detail;
            state.filter = 'all';
            renderHistory();
            renderDetail();
        } catch (err) {
            showError(err.message || '加载历史详情失败');
        }
    }

    async function handleUpload(event) {
        event.preventDefault();
        if (!state.selectedFile || state.uploading) {
            return;
        }

        hideError();
        setUploading(true);

        try {
            const formData = new FormData();
            formData.append('file', state.selectedFile);
            formData.append('deduplicateWithHistory', String(els.deduplicateWithHistory.checked));

            const response = await fetch('/api/uploads', {
                method: 'POST',
                body: formData
            });

            if (!response.ok) {
                throw new Error(await extractErrorMessage(response));
            }

            const detail = await response.json();
            state.currentDetail = detail;
            state.filter = 'all';

            // Reset file selector after successful upload
            els.csvFileInput.value = '';
            setSelectedFile(null);

            renderDetail();
            await loadHistory(false);
        } catch (err) {
            showError(err.message || '上传校验失败');
        } finally {
            setUploading(false);
        }
    }

    function renderHistory() {
        if (!state.history.length) {
            els.historyEmpty.classList.remove('hidden');
            els.historyList.innerHTML = '';
            return;
        }

        els.historyEmpty.classList.add('hidden');
        const activeId = state.currentDetail ? state.currentDetail.id : null;

        els.historyList.innerHTML = state.history.map((item) => {
            const isActive = item.id === activeId;
            return `
                <li class="history-item ${isActive ? 'active' : ''}" data-id="${item.id}">
                    <div class="history-file">${escapeHtml(item.fileName)}</div>
                    <div class="history-time">${escapeHtml(item.uploadedAt)}</div>
                    <div class="history-stats">
                        <span class="mini-badge">共 ${item.totalCount} 条</span>
                        <span class="mini-badge ok">合格 ${item.validCount}</span>
                        <span class="mini-badge err">不合格 ${item.invalidCount}</span>
                    </div>
                </li>
            `;
        }).join('');
    }

    function renderDetail() {
        const detail = state.currentDetail;
        if (!detail) {
            els.noSelectionState.classList.remove('hidden');
            els.resultPanel.classList.add('hidden');
            return;
        }

        els.noSelectionState.classList.add('hidden');
        els.resultPanel.classList.remove('hidden');

        els.detailFileName.textContent = detail.fileName;
        els.detailUploadedAt.textContent = `上传时间：${detail.uploadedAt}（记录 #${detail.id}）`;
        els.downloadValidLink.href = `/api/uploads/${encodeURIComponent(detail.id)}/download/valid`;
        els.downloadInvalidLink.href = `/api/uploads/${encodeURIComponent(detail.id)}/download/invalid`;

        els.statTotal.textContent = String(detail.totalCount);
        els.statValid.textContent = String(detail.validCount);
        els.statInvalid.textContent = String(detail.invalidCount);

        els.filterCountAll.textContent = String(detail.totalCount);
        els.filterCountValid.textContent = String(detail.validCount);
        els.filterCountInvalid.textContent = String(detail.invalidCount);

        els.filterButtons.forEach((btn) => {
            btn.classList.toggle('active', btn.dataset.filter === state.filter);
        });

        renderTableRows();
    }

    function renderTableRows() {
        const detail = state.currentDetail;
        if (!detail) {
            return;
        }

        const filteredRows = detail.rows.filter((row) => {
            if (state.filter === 'valid') return row.valid;
            if (state.filter === 'invalid') return !row.valid;
            return true;
        });

        if (!detail.rows.length) {
            els.resultTableBody.innerHTML = '';
            els.tableEmptyHint.textContent = '该 CSV 文件仅包含表头，共 0 条数据记录，可直接下载仅含表头的 valid.csv 或 invalid.csv。';
            els.tableEmptyHint.classList.remove('hidden');
            return;
        }

        if (!filteredRows.length) {
            els.resultTableBody.innerHTML = '';
            els.tableEmptyHint.textContent = '当前筛选条件下暂无记录。';
            els.tableEmptyHint.classList.remove('hidden');
            return;
        }

        els.tableEmptyHint.classList.add('hidden');
        els.resultTableBody.innerHTML = filteredRows.map((row) => {
            const statusHtml = row.valid
                ? '<span class="status-tag status-valid">合格</span>'
                : '<span class="status-tag status-invalid">不合格</span>';

            const errorsHtml = row.errors && row.errors.length
                ? `<span class="error-text">${escapeHtml(row.errors.join('；'))}</span>`
                : '<span class="muted-cell">-</span>';

            const formatCell = (val) => val
                ? escapeHtml(val)
                : '<span class="muted-cell">（空）</span>';

            return `
                <tr>
                    <td>${row.rowNumber}</td>
                    <td>${formatCell(row.name)}</td>
                    <td>${formatCell(row.email)}</td>
                    <td>${formatCell(row.department)}</td>
                    <td>${statusHtml}</td>
                    <td>${errorsHtml}</td>
                </tr>
            `;
        }).join('');
    }

    // Event bindings
    els.csvFileInput.addEventListener('change', (e) => {
        const file = e.target.files && e.target.files[0];
        setSelectedFile(file);
    });

    els.dropZone.addEventListener('dragover', (e) => {
        e.preventDefault();
        els.dropZone.classList.add('drag-over');
    });

    els.dropZone.addEventListener('dragleave', () => {
        els.dropZone.classList.remove('drag-over');
    });

    els.dropZone.addEventListener('drop', (e) => {
        e.preventDefault();
        els.dropZone.classList.remove('drag-over');
        if (state.uploading) return;
        const file = e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0];
        if (file) {
            setSelectedFile(file);
        }
    });

    els.uploadForm.addEventListener('submit', handleUpload);
    els.closeErrorBtn.addEventListener('click', hideError);
    els.refreshHistoryBtn.addEventListener('click', () => loadHistory(false));

    els.historyList.addEventListener('click', (e) => {
        const item = e.target.closest('.history-item');
        if (!item) return;
        const id = Number(item.dataset.id);
        if (!Number.isNaN(id)) {
            openHistoryDetail(id);
        }
    });

    els.filterButtons.forEach((btn) => {
        btn.addEventListener('click', () => {
            state.filter = btn.dataset.filter || 'all';
            els.filterButtons.forEach((b) => b.classList.toggle('active', b === btn));
            renderTableRows();
        });
    });

    // Initial load
    loadHistory(true);
})();
