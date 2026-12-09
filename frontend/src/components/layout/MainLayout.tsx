import React from 'react';
import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../../app/providers/AuthProvider';
import { Sidebar } from './Sidebar';
import { Navbar } from './Navbar';

export const MainLayout: React.FC = () => {
  const { role } = useAuth();
  const { pathname } = useLocation();
  const isHousekeeper = role === 'HOUSEKEEPER';
  const redirectToHousekeeping = isHousekeeper && pathname.replace(/\/$/, '') !== '/housekeeping';

  return (
    <div
      style={{
        display: 'flex',
        height: '100vh',
        width: '100vw',
        overflow: 'hidden',
        backgroundColor: '#f8f5ec',
        position: 'relative',
      }}
    >
      {/* 1. Independent Fixed Sidebar (Position Fixed, 100vh, never stretches with content) */}
      {!isHousekeeper && <Sidebar />}

      {/* 2. Main Content Wrapper: Offset by Sidebar width, fixed 100vh with internal scroll */}
      <div
        style={{
          marginLeft: isHousekeeper ? 0 : '260px',
          width: isHousekeeper ? '100%' : 'calc(100vw - 260px)',
          height: '100vh',
          display: 'flex',
          flexDirection: 'column',
          overflow: 'hidden',
          backgroundColor: '#f8f5ec',
        }}
      >
        <Navbar />
        <main
          style={{
            flex: 1,
            minHeight: 0,
            overflowY: 'auto',
            scrollbarGutter: 'stable',
            padding: '24px 32px',
            backgroundColor: '#f8f5ec',
            color: '#482e24',
          }}
        >
          {redirectToHousekeeping ? <Navigate to="/housekeeping" replace /> : <Outlet />}
        </main>
      </div>
    </div>
  );
};
