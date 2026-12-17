import React from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { useAuth } from '../../app/providers/AuthProvider';
import { Role } from '../../types/rbac.types';
import { ForbiddenView } from './ForbiddenView';

interface ProtectedRouteProps {
  children: React.ReactElement;
  allowedRoles?: Role[];
}

export const ProtectedRoute: React.FC<ProtectedRouteProps> = ({ children, allowedRoles }) => {
  const { isAuthenticated, hasRole, sessionExpired, manualLogout } = useAuth();
  const location = useLocation();

  // BR-77: kiểm tra đăng nhập (401 -> /login) trước, vai trò (403) sau.
  if (!isAuthenticated) {
    return <Navigate to="/login" state={{ from: manualLogout ? undefined : location, sessionExpired }} replace />;
  }

  if (allowedRoles && !hasRole(allowedRoles)) {
    return <ForbiddenView deniedUrl={location.pathname} />;
  }

  return children;
};
