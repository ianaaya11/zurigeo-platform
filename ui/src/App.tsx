import { Navigate, Route, Routes } from 'react-router';
import { LiveFeedProvider } from './api/live';
import { useAuth } from './auth/AuthContext';
import { Shell } from './components/Shell';
import { CasesPage } from './pages/CasesPage';
import { OpsPage } from './pages/OpsPage';
import { SignIn } from './pages/SignIn';
import { ZonesPage } from './pages/ZonesPage';

export function App() {
  const { session, signOut } = useAuth();
  if (!session) return <SignIn />;
  return (
    <LiveFeedProvider token={session.token} onUnauthorized={signOut}>
      <Routes>
        <Route element={<Shell />}>
          <Route index element={<OpsPage />} />
          <Route path="cases" element={<CasesPage />} />
          <Route path="zones" element={<ZonesPage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
    </LiveFeedProvider>
  );
}
