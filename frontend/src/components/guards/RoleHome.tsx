import React from 'react';
import { Navigate } from 'react-router-dom';
import { useAuth } from '../../app/providers/AuthProvider';
import { getDefaultRoute } from '../../utils/rbac';

/** Điều hướng "/" và đường dẫn lạ về trang làm việc mặc định của vai trò. */
export const RoleHome: React.FC = () => {
  const { role } = useAuth();
  return <Navigate to={role ? getDefaultRoute(role) : '/login'} replace />;
};
