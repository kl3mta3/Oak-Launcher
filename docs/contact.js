{
  const email = String((window.OAK_LINKS || {}).supportEmail || "").trim();
  if (/^[^\s@?&]+@[^\s@?&]+\.[^\s@?&]+$/.test(email)) {
    const link = document.createElement("a");
    link.href = `mailto:${email}`;
    link.textContent = email;
    document.querySelector("[data-contact]").prepend("Email ", link, ". You can also use GitHub. ");
  }
}
