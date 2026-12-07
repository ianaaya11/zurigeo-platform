import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { fetchEventSource } from '@microsoft/fetch-event-source';
import { useQueryClient } from '@tanstack/react-query';
import { keys } from './queries';
import type { Alert } from './types';

export type FeedState = 'connecting' | 'live' | 'reconnecting';

interface LiveState {
  state: FeedState;
  /** Alert ids pushed since this page loaded, newest first, for highlighting in the queue. */
  fresh: ReadonlySet<number>;
  lastEventAt: number | null;
}

const LiveContext = createContext<LiveState>({ state: 'connecting', fresh: new Set(), lastEventAt: null });

class Fatal extends Error {}

/**
 * Subscribes to GET /api/alerts/stream (server-sent events). fetch-event-source rather than
 * EventSource because the stream needs the Authorization header. The server pushes "alert" and
 * "case" events; each one invalidates the matching queries, so lists refetch instead of being
 * patched by hand. The server ends a connection after 30 minutes; we reconnect.
 */
export function LiveFeedProvider({ token, onUnauthorized, children }: {
  token: string;
  onUnauthorized: () => void;
  children: ReactNode;
}) {
  const qc = useQueryClient();
  const [state, setState] = useState<FeedState>('connecting');
  const [fresh, setFresh] = useState<ReadonlySet<number>>(new Set());
  const [lastEventAt, setLastEventAt] = useState<number | null>(null);

  useEffect(() => {
    const ctrl = new AbortController();
    void fetchEventSource('/api/alerts/stream', {
      signal: ctrl.signal,
      headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
      openWhenHidden: true,
      async onopen(res) {
        if (res.status === 401 || res.status === 403) throw new Fatal('unauthorized');
        if (!res.ok) throw new Error(`stream ${res.status}`);
        setState('live');
      },
      onmessage(ev) {
        if (ev.event === 'alert') {
          setLastEventAt(Date.now());
          const id = alertId(ev.data);
          if (id != null) setFresh((s) => new Set([id, ...s].slice(0, 50)));
          void qc.invalidateQueries({ queryKey: keys.alerts });
          void qc.invalidateQueries({ queryKey: keys.detections });
        } else if (ev.event === 'case') {
          setLastEventAt(Date.now());
          void qc.invalidateQueries({ queryKey: keys.cases });
          void qc.invalidateQueries({ queryKey: keys.alerts }); // case work moves the alert too
        }
      },
      onclose() {
        throw new Error('closed'); // retry: the server ends long-lived connections on purpose
      },
      onerror(err) {
        if (err instanceof Fatal) {
          onUnauthorized();
          throw err; // stop retrying
        }
        setState('reconnecting');
        return 3000;
      },
    }).catch(() => {});
    return () => ctrl.abort();
  }, [token, qc, onUnauthorized]);

  return <LiveContext.Provider value={{ state, fresh, lastEventAt }}>{children}</LiveContext.Provider>;
}

function alertId(data: string): number | null {
  try {
    const a = JSON.parse(data) as Partial<Alert> & { alertId?: number };
    return typeof a.alertId === 'number' ? a.alertId : typeof a.id === 'number' ? a.id : null;
  } catch {
    return null;
  }
}

export function useLive(): LiveState {
  return useContext(LiveContext);
}
