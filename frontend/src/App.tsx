import { useEffect, useState } from "react";
import { NavLink, Route, Routes } from "react-router-dom";
import { formatUsd, getJson } from "./api";
import OverviewPage from "./pages/OverviewPage";
import SetupPage from "./pages/SetupPage";
import DesignComparisonPage from "./pages/DesignComparisonPage";
import ResultsPage from "./pages/ResultsPage";
import RunPage from "./pages/RunPage";
import AgentsPage from "./pages/AgentsPage";
import TasksPage from "./pages/TasksPage";
import ToolingPage from "./pages/ToolingPage";
import LivePage from "./pages/LivePage";
import RunsPage from "./pages/RunsPage";
import BatchesPage from "./pages/BatchesPage";
import PerformancePage from "./pages/PerformancePage";

type TodaySpend = {
  estimatedCostUsd?: number | null;
  pricedRuns?: number;
  imputedRuns?: number;
  assumedRuns?: number;
  costNote?: string;
  day?: string;
};

export default function App() {
  return (
    <div className="app">
      <aside className="sidebar">
        <div className="brand">
          Agentic Language Benchmark
          <span>Local research dashboard</span>
        </div>
        <nav aria-label="Workspace">
          <NavLink to="/" end>Overview</NavLink>
          <NavLink to="/setup"><span className="nav-play" aria-hidden="true" /><span>Launch batch</span></NavLink>
          <NavLink to="/design"><span className="nav-emoji" aria-hidden="true">🧪</span> Design comparison</NavLink>
          <NavLink to="/live"><span className="nav-emoji" aria-hidden="true">👀</span> Live monitor</NavLink>
          <NavLink to="/runs"><span className="nav-emoji" aria-hidden="true">✅</span> Runs</NavLink>
          <NavLink to="/batches"><span className="nav-emoji" aria-hidden="true">📦</span> Batches</NavLink>
          <NavLink to="/performance"><span className="nav-emoji" aria-hidden="true">⏱</span> Performance</NavLink>
          <NavLink to="/results"><span className="nav-emoji" aria-hidden="true">📊</span> Comparisons</NavLink>
        </nav>
        <nav className="sidebar-config" aria-label="Configuration">
          <NavLink to="/agents"><span className="nav-emoji" aria-hidden="true">🤖</span> Agents</NavLink>
          <NavLink to="/tasks"><span className="nav-emoji" aria-hidden="true">🗂️</span> Coding tasks</NavLink>
          <NavLink to="/tooling"><span className="nav-emoji" aria-hidden="true">🛠️</span> Skills / MCP / Tools</NavLink>
        </nav>
        <SidebarSpend />
      </aside>
      <main className="main">
        <Routes>
          <Route path="/" element={<OverviewPage />} />
          <Route path="/live" element={<LivePage />} />
          <Route path="/runs" element={<RunsPage />} />
          <Route path="/batches" element={<BatchesPage />} />
          <Route path="/tasks" element={<TasksPage />} />
          <Route path="/tooling" element={<ToolingPage />} />
          <Route path="/setup" element={<SetupPage />} />
          <Route path="/design" element={<DesignComparisonPage />} />
          <Route path="/performance" element={<PerformancePage />} />
          <Route path="/results" element={<ResultsPage />} />
          <Route path="/results/:comparisonId" element={<ResultsPage />} />
          <Route path="/runs/:id" element={<RunPage />} />
          <Route path="/agents" element={<AgentsPage />} />
        </Routes>
      </main>
    </div>
  );
}

function SidebarSpend() {
  const [spend, setSpend] = useState<TodaySpend | null>(null);

  useEffect(() => {
    let cancelled = false;
    function load() {
      getJson<TodaySpend>("/api/spend/today")
        .then((next) => {
          if (!cancelled) setSpend(next);
        })
        .catch(() => {
          /* keep last value */
        });
    }
    load();
    const id = window.setInterval(load, 15000);
    return () => {
      cancelled = true;
      window.clearInterval(id);
    };
  }, []);

  const imputed = spend?.imputedRuns ?? 0;
  return (
    <div className="sidebar-foot">
      <div className="sidebar-spend">
        <strong>{formatUsd(spend?.estimatedCostUsd)}</strong>
        <span>total est. spent today</span>
        {imputed > 0 ? <small>Includes {imputed} inferred {imputed === 1 ? "cost" : "costs"}</small> : null}
      </div>
    </div>
  );
}
