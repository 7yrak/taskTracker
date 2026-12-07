export interface Member {
  id: number;
  name: string;
  email: string;
  role?: string;
  createdAt: string;
  projectNames: string[];
  taskCount: number;
  active: boolean;
}

export interface MemberUsage {
  pendingTasks: { id: number; title: string; project: string }[];
  doneTasks: number;
  projectNames: string[];
  futureAssignments: number;
  deletable: boolean;
}

export interface MemberRequest {
  name: string;
  email: string;
  role?: string;
}
