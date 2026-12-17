import React, { useEffect, useRef } from 'react';
import { Menu } from 'lucide-react';
import { Outlet, useLocation } from 'react-router-dom';
import { Sidebar } from './Sidebar';
import { Navbar } from './Navbar';
import './MainLayout.css';

export const MainLayout: React.FC = () => {
  const location = useLocation();
  const mobileMenu = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    mobileMenu.current?.close();
  }, [location.key]);

  useEffect(() => {
    const mobile = window.matchMedia('(max-width: 767px)');
    const closeOnDesktop = () => {
      if (!mobile.matches) mobileMenu.current?.close();
    };
    mobile.addEventListener('change', closeOnDesktop);
    return () => mobile.removeEventListener('change', closeOnDesktop);
  }, []);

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
      <div className="hms-desktop-sidebar"><Sidebar /></div>
      {(
        <dialog ref={mobileMenu} className="hms-mobile-menu" aria-label="Menu điều hướng">
          <button type="button" className="hms-mobile-menu-close" onClick={() => mobileMenu.current?.close()}>
            Đóng menu
          </button>
          <Sidebar onNavigate={() => mobileMenu.current?.close()} />
        </dialog>
      )}

      {/* 2. Main Content Wrapper: Offset by Sidebar width, fixed 100vh with internal scroll */}
      <div
        className="hms-workspace"
        style={{
          height: '100vh',
          display: 'flex',
          flexDirection: 'column',
          overflow: 'hidden',
          backgroundColor: '#f8f5ec',
        }}
      >
        <Navbar menuButton={(
          <button type="button" className="hms-mobile-menu-trigger" aria-label="Mở menu điều hướng"
            onClick={() => mobileMenu.current?.showModal()}>
            <Menu size={22} aria-hidden="true" />
          </button>
        )} />
        <main
          className="hms-workspace-main"
          style={{
            flex: 1,
            minHeight: 0,
            overflowY: 'auto',
            scrollbarGutter: 'stable',
            backgroundColor: '#f8f5ec',
            color: '#482e24',
          }}
        >
          <Outlet />
        </main>
      </div>
    </div>
  );
};
