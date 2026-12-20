/** Module boundaries for the Makarra. Every rule has severity "error". */
module.exports = {
  options: {
    doNotFollow: { path: "node_modules" },
    // Workers runtime modules, provided by workerd like Node built-ins (ADR-041).
    builtInModules: { add: ["cloudflare:workers"] },
    tsPreCompilationDeps: true,
    tsConfig: { fileName: "tsconfig.json" },
    enhancedResolveOptions: {
      exportsFields: ["exports"],
      conditionNames: ["import", "types", "default"],
      extensions: [".ts", ".js", ".json"],
    },
  },
  forbidden: [
    {
      name: "domain-pure",
      comment: "src/domain has no HTTP, D1, dashboard, or route imports",
      severity: "error",
      from: { path: "^src/domain/" },
      to: {
        path: "^src/(db|routes|dashboard)/|^src/(app|index|auth|http|schemas|openapi)\\.ts|node_modules/hono/",
      },
    },
    {
      name: "db-not-http",
      comment: "src/db does not import Hono, routes, or the dashboard",
      severity: "error",
      from: { path: "^src/db/" },
      to: { path: "^src/(routes|dashboard)/|^src/(app|index)\\.ts|node_modules/hono/" },
    },
    {
      name: "dashboard-not-storage",
      comment: "The dashboard renders a view and does not import D1 modules or Hono",
      severity: "error",
      from: { path: "^src/dashboard/" },
      to: { path: "^src/(db|routes)/|^src/(app|index)\\.ts|node_modules/hono/" },
    },
    {
      name: "mcp-not-routes",
      comment:
        "Move the shared function to src/services. src/mcp does not import src/routes (ADR-008, ADR-025).",
      severity: "error",
      from: { path: "^src/mcp/" },
      to: { path: "^src/routes/" },
    },
    {
      name: "services-not-http",
      comment:
        "Keep HTTP in src/routes. src/services does not import Hono or src/routes (ADR-008, ADR-025).",
      severity: "error",
      from: { path: "^src/services/" },
      to: { path: "^src/routes/|node_modules/hono/" },
    },
    {
      name: "no-circular",
      comment: "No import cycles",
      severity: "error",
      from: {},
      to: { circular: true },
    },
    {
      name: "no-orphans",
      comment: "Every module except the Worker entry is imported",
      severity: "error",
      from: { orphan: true, pathNot: "^src/index\\.ts$" },
      to: {},
    },
    {
      name: "not-to-dev-dep",
      comment: "Production source does not import devDependencies",
      severity: "error",
      from: { path: "^src/" },
      to: { dependencyTypes: ["npm-dev"] },
    },
    {
      name: "not-to-unresolvable",
      comment: "Every import resolves",
      severity: "error",
      from: { path: "^src/" },
      to: { couldNotResolve: true },
    },
  ],
};
