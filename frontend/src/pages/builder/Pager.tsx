import type { ReactNode } from "react";
import styles from "./Builder.module.css";

export function Pager({ count, page, setPage, pageSize, children }: {
  count: number; page: number; setPage: (page: number) => void; pageSize: number; children?: ReactNode;
}) {
  if (count <= pageSize && !children) return null;
  return <div className={styles.pager}>
    <span className="hint">{count ? page * pageSize + 1 : 0}–{Math.min((page + 1) * pageSize, count)} of {count}</span>
    {children}
    <button type="button" className="secondary compact" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
    <button type="button" className="secondary compact" disabled={(page + 1) * pageSize >= count} onClick={() => setPage(page + 1)}>Next</button>
  </div>;
}
