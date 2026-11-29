(() => {
  const root = document.documentElement;
  const preferences = {
    mode: ["system", "light", "dark"],
    palette: ["lavender", "mint", "blue"]
  };
  const storageKey = "expense-tracker.pages.appearance";

  let saved = {};
  try {
    saved = JSON.parse(localStorage.getItem(storageKey) ?? "{}") ?? {};
  } catch {
    // The controls also work when browser storage is unavailable.
  }

  for (const [name, values] of Object.entries(preferences)) {
    root.dataset[name] = values.includes(saved[name]) ? saved[name] : values[0];
  }

  document.addEventListener("DOMContentLoaded", () => {
    const form = document.querySelector(".appearance-preview");
    for (const name of Object.keys(preferences)) {
      form.elements.namedItem(name).value = root.dataset[name];
    }

    form.addEventListener("change", (event) => {
      const { name, value } = event.target;
      if (!preferences[name]?.includes(value)) return;

      root.dataset[name] = value;
      try {
        localStorage.setItem(storageKey, JSON.stringify({
          mode: root.dataset.mode,
          palette: root.dataset.palette
        }));
      } catch {
        // Keep the selected appearance for the current page.
      }
    });

    form.hidden = false;
  });
})();
