import { useSearchParams } from 'react-router';
import type { Domain } from '../api/types';

/** The domain filter lives in the URL (?domain=FISHING), so it survives reloads and links. */
export function useDomain(): [Domain | undefined, (d: Domain | undefined) => void] {
  const [params, setParams] = useSearchParams();
  const raw = params.get('domain');
  const domain = raw === 'MINING' || raw === 'FISHING' ? raw : undefined;
  const set = (d: Domain | undefined) =>
    setParams(
      (p) => {
        if (d) p.set('domain', d);
        else p.delete('domain');
        return p;
      },
      { replace: true },
    );
  return [domain, set];
}
