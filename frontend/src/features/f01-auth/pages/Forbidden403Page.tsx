import React from 'react';
import { useLocation } from 'react-router-dom';
import { ForbiddenView } from '../../../components/guards/ForbiddenView';

/** Route /403 dự phòng (liên kết cũ); luồng chính hiển thị ForbiddenView ngay tại URL bị chặn. */
export const Forbidden403Page: React.FC = () => {
  const location = useLocation();
  const deniedUrl = (location.state as { deniedUrl?: string } | null)?.deniedUrl;
  return <ForbiddenView deniedUrl={deniedUrl} />;
};
