document.addEventListener("DOMContentLoaded", async () => {
    const NEW = "52em";
    const re = /76\.234375em|76\.25em/g;

    for (const link of document.querySelectorAll('link[rel="stylesheet"][href]')) {
        const url = new URL(link.href, location.href);

        // Only same-origin stylesheets (GitHub Pages / MkDocs will be)
        if (url.origin !== location.origin) continue;

        const css = await (await fetch(url)).text();
        if (!re.test(css)) continue;

        const style = document.createElement("style");
        style.textContent = css.replace("60em", "40em")
            .replace("59.984375em", "39.984375em")
            .replace(/76\.234375em|76\.25em/g, "52em");
        document.head.appendChild(style);

        link.disabled = true; // disable original so it doesn't override
    }
});
