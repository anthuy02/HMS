import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Brush, CircleCheck, Clock, RefreshCw } from 'lucide-react';
import { serviceHkService } from '../../../api/services/serviceHk.service';
import { useAuth } from '../../../app/providers/AuthProvider';
import { useNotification } from '../../../app/providers/NotificationProvider';
import { Button } from '../../../components/common/Button';
import { ConfirmModal } from '../../../components/common/ConfirmModal';
import { LuxurySelect } from '../../../components/common/FormControls';
import { PageHeader } from '../../../components/common/PageHeader';
import { StatusBadge } from '../../../components/common/StatusBadge';
import type { CleaningTask } from '../../../types/room.types';
import './HousekeepingBoardPage.css';

const taskTimeFormat = new Intl.DateTimeFormat('vi-VN', {
  hour: '2-digit',
  minute: '2-digit',
  timeZone: 'Asia/Ho_Chi_Minh',
});

export function HousekeepingBoardPage() {
  const { user, role } = useAuth();
  const { notify } = useNotification();
  const queryClient = useQueryClient();
  const isHousekeeper = role === 'HOUSEKEEPER';
  const [taskToComplete, setTaskToComplete] = useState<CleaningTask | null>(null);
  const [assigneeIds, setAssigneeIds] = useState<Record<string, string>>({});

  const tasksQuery = useQuery({
    queryKey: ['cleaning-tasks', user?.id, role],
    queryFn: serviceHkService.getCleaningTasks,
  });
  const housekeepersQuery = useQuery({
    queryKey: ['cleaning-housekeepers', user?.id, role],
    queryFn: serviceHkService.getHousekeepers,
    enabled: role === 'MANAGER' || role === 'RECEPTIONIST',
  });
  const openTasks = (tasksQuery.data ?? []).filter((task) => {
    if (task.status !== 'PENDING' && task.status !== 'IN_PROGRESS') return false;
    if (!isHousekeeper) return true;
    return task.assignedHousekeeperId === user?.id || (task.status === 'PENDING' && !task.assignedHousekeeperId);
  });

  const taskMutation = useMutation({
    mutationFn: (task: CleaningTask) => {
      if (!user || !isHousekeeper) throw new Error('Chỉ nhân viên buồng phòng có thể cập nhật nhiệm vụ.');
      return task.status === 'PENDING'
        ? serviceHkService.startCleaningTask(task.id, user.id, user.fullName)
        : serviceHkService.completeCleaningTask(task.id, user.id);
    },
    onSuccess: async (_updatedTask, task) => {
      const completed = task.status === 'IN_PROGRESS';
      setTaskToComplete(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['cleaning-tasks'] }),
        completed && queryClient.invalidateQueries({ queryKey: ['rooms'] }),
      ]);
      notify({
        title: completed ? 'Đã hoàn tất dọn phòng' : 'Đã bắt đầu dọn phòng',
        message: completed ? `Phòng ${task.roomNumber} đã sẵn sàng đón khách.` : `Bạn đang phụ trách phòng ${task.roomNumber}.`,
        type: 'success',
      });
    },
    onError: (error) => {
      setTaskToComplete(null);
      void queryClient.invalidateQueries({ queryKey: ['cleaning-tasks'] });
      notify({
        title: 'Không cập nhật được nhiệm vụ',
        message: error.message,
        type: 'error',
      });
    },
  });

  const assignMutation = useMutation({
    mutationFn: ({ taskId, housekeeperId }: { taskId: string; housekeeperId: string }) =>
      serviceHkService.assignCleaningTask(taskId, housekeeperId.trim()),
    onSuccess: async (_task, variables) => {
      setAssigneeIds((current) => ({ ...current, [variables.taskId]: '' }));
      await queryClient.invalidateQueries({ queryKey: ['cleaning-tasks'] });
      notify({ title: 'Đã giao nhiệm vụ', message: 'Danh sách nhiệm vụ đã được cập nhật.', type: 'success' });
    },
    onError: (error) => {
      void queryClient.invalidateQueries({ queryKey: ['cleaning-tasks'] });
      void queryClient.invalidateQueries({ queryKey: ['cleaning-housekeepers'] });
      notify({ title: 'Không giao được nhiệm vụ', message: error.message, type: 'error' });
    },
  });

  return (
    <div className="housekeeping-board">
      <PageHeader
        title="Công việc dọn phòng"
        subtitle="Danh sách phòng cần dọn"
        style={{ alignItems: 'center', borderBottom: '1px solid #e7dfd2', paddingBottom: '18px' }}
        actions={
          <Button
            variant="secondary"
            icon={<RefreshCw size={15} />}
            disabled={tasksQuery.isFetching || taskMutation.isPending}
            onClick={() => {
              void tasksQuery.refetch();
              if (!isHousekeeper) void housekeepersQuery.refetch();
            }}
          >
            {tasksQuery.isFetching ? 'Đang làm mới…' : 'Làm mới'}
          </Button>
        }
      />

      {!isHousekeeper && housekeepersQuery.isError && (
        <p className="housekeeping-board__message" role="alert">Không tải được danh sách nhân viên. Bấm “Làm mới” để thử lại.</p>
      )}
      {!isHousekeeper && housekeepersQuery.isSuccess && housekeepersQuery.data.length === 0 && (
        <p className="housekeeping-board__message" role="status">Không có nhân viên buồng phòng đang hoạt động.</p>
      )}

      {tasksQuery.isPending ? (
        <p className="housekeeping-board__message" role="status">Đang tải danh sách nhiệm vụ…</p>
      ) : tasksQuery.isError ? (
        <p className="housekeeping-board__message" role="alert">Không tải được danh sách nhiệm vụ. Bấm “Làm mới” để thử lại.</p>
      ) : (
        <section className="housekeeping-board__section hms-fade-up" aria-labelledby="cleaning-tasks">
          <h2 id="cleaning-tasks">Phòng cần dọn <span>{openTasks.length}</span></h2>
          {openTasks.length === 0 ? (
            <p className="housekeeping-board__message">Hiện chưa có phòng cần dọn.</p>
          ) : (
            <div className="housekeeping-board__grid">
              {openTasks.map((task) => {
                const inProgress = task.status === 'IN_PROGRESS';
                const createdAt = task.createdAt ? new Date(task.createdAt) : null;
                return (
                  <article key={task.id} className="housekeeping-board__card">
                    <div className="housekeeping-board__card-heading">
                      <h3>
                        Phòng {task.roomNumber}
                        {task.roomType && <span>{task.roomType}</span>}
                      </h3>
                      <StatusBadge status={task.status} />
                    </div>
                    {createdAt && Number.isFinite(createdAt.getTime()) && (
                      <p className="housekeeping-board__meta">
                        <Clock size={14} aria-hidden="true" />
                        Tạo lúc <time dateTime={task.createdAt}>{taskTimeFormat.format(createdAt)}</time>
                      </p>
                    )}
                    {!isHousekeeper && task.assignedHousekeeperName && (
                      <p className="housekeeping-board__meta">Phụ trách: {task.assignedHousekeeperName}</p>
                    )}
                    {!isHousekeeper && (
                      <form className="housekeeping-board__assignment" onSubmit={(event) => {
                        event.preventDefault();
                        assignMutation.mutate({ taskId: task.id, housekeeperId: assigneeIds[task.id] ?? '' });
                      }}>
                        <LuxurySelect
                          id={`assignee-${task.id}`}
                          label="Nhân viên buồng phòng"
                          placeholder="Chọn nhân viên"
                          value={assigneeIds[task.id] ?? ''}
                          onChange={(event) => setAssigneeIds((current) => ({ ...current, [task.id]: event.target.value }))}
                          disabled={!housekeepersQuery.isSuccess || housekeepersQuery.data.length === 0}
                          containerStyle={{ flex: 1, minWidth: 180 }}
                          options={(housekeepersQuery.data ?? []).map((housekeeper) => ({
                            value: housekeeper.id,
                            label: `${housekeeper.displayName} (${housekeeper.username})`,
                          }))}
                        />
                        <Button type="submit" variant="secondary" disabled={assignMutation.isPending || !housekeepersQuery.isSuccess || !assigneeIds[task.id]?.trim() || !housekeepersQuery.data.some((housekeeper) => housekeeper.id === assigneeIds[task.id])}>
                          {task.assignedHousekeeperId ? 'Giao lại' : 'Giao việc'}
                        </Button>
                      </form>
                    )}
                    {isHousekeeper && (
                      <div className="housekeeping-board__actions">
                        <Button
                          variant={inProgress ? 'primary' : 'secondary'}
                          icon={inProgress ? <CircleCheck size={16} /> : <Brush size={16} />}
                          disabled={taskMutation.isPending}
                          onClick={() => inProgress ? setTaskToComplete(task) : taskMutation.mutate(task)}
                        >
                          {inProgress ? 'Đánh dấu đã dọn xong' : 'Nhận & Bắt đầu dọn'}
                        </Button>
                      </div>
                    )}
                  </article>
                );
              })}
            </div>
          )}
        </section>
      )}

      {taskToComplete && (
        <ConfirmModal
          isOpen
          title={`Hoàn tất dọn phòng ${taskToComplete.roomNumber}`}
          message="Xác nhận phòng đã dọn xong và sẵn sàng đón khách mới?"
          confirmText="Xác nhận đã dọn xong"
          isLoading={taskMutation.isPending}
          onConfirm={() => taskMutation.mutate(taskToComplete)}
          onCancel={() => {
            if (!taskMutation.isPending) setTaskToComplete(null);
          }}
        />
      )}
    </div>
  );
}
