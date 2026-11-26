/** Module boundaries for the fitness tracker. Every rule has severity "error". */
module.exports = {
  options: {
    doNotFollow: { path: "node_modules" },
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
