// The public site. No session; the static files under public/ are served before the Worker.
function publicDocument(summary: string, description: string) {
  return { get: { summary, security: [], responses: { "200": { description } } } };
}

function offHostRedirect(summary: string) {
  return {
    get: { summary, security: [], responses: { "301": { description: "Permanent redirect" } } },
  };
}

export const paths17 = {
  "/": publicDocument(
    "German landing page with the download link",
    "Public HTML. A signed-in visitor also gets a link to /dashboard.",
  ),
  "/impressum": publicDocument("Impressum", "Public HTML"),
  "/mcp-setup": publicDocument("German MCP setup guide", "Public HTML. No account or token data."),
  "/datenschutz": offHostRedirect("Privacy policy on privacy.stammkneipe.dev"),
  "/support": offHostRedirect("Support page on privacy.stammkneipe.dev"),
  "/robots.txt": publicDocument("Crawler rules", "Plain text"),
  "/sitemap.xml": publicDocument("Public pages on this host", "XML sitemap"),
};
