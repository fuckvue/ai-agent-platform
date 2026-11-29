(function () {
    const storageKey = 'ai_tenant';
    const selected = localStorage.getItem(storageKey) || 'default';
    const current = () => selected;
    const request = (url, options) => {
        const headers = new Headers(options && options.headers);
        headers.set('X-Tenant-Id', current());
        return fetch(url, Object.assign({}, options, {headers}));
    };
    const mount = async select => {
        try {
            // Discover memberships from the public entry point, even after revocation.
            const response = await fetch('/ai/tenants');
            const body = await response.json();
            const tenants = body.data && body.data.tenants;
            if (!Array.isArray(tenants)) return;
            select.replaceChildren(...tenants.map(tenant => new Option(tenant.name || tenant.tenantId, tenant.tenantId)));
            if (!tenants.some(tenant => tenant.tenantId === current())) {
                localStorage.removeItem(storageKey);
                location.reload();
                return;
            }
            select.value = current();
            select.disabled = tenants.length < 2;
            select.onchange = () => {
                localStorage.setItem(storageKey, select.value);
                location.reload();
            };
        } catch (ignored) {
            // Preserve the selected tenant on a transient failure.
        }
    };
    window.aiTenant = {current, request, mount};
})();
